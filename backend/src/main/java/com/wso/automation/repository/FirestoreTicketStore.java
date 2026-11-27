package com.wso.automation.repository;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.google.cloud.Timestamp;
import com.google.cloud.firestore.*;
import com.wso.automation.config.Settings;
import com.wso.automation.model.Records.AuditLog;
import com.wso.automation.model.Records.Ticket;
import com.wso.automation.model.Records.OperationalSettings;
import jakarta.annotation.PreDestroy;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Function;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Repository;

@Repository
@ConditionalOnProperty(name = "wso.live", havingValue = "true")
public class FirestoreTicketStore implements TicketStore {
    private final Firestore firestore;
    private final ObjectMapper mapper;
    private final int retentionDays;

    public FirestoreTicketStore(Settings settings, ObjectMapper mapper) {
        this.mapper = mapper;
        retentionDays = settings.retentionDays();
        firestore = FirestoreOptions.newBuilder().setProjectId(settings.project())
            .setDatabaseId(settings.automationDatabase()).build().getService();
    }

    @Override
    public <T> T update(String id, Function<Ticket, Change<T>> action) {
        DocumentReference ref = firestore.collection("tickets").document(id);
        return await(firestore.runTransaction(transaction -> {
            Ticket current = decode(transaction.get(ref).get(10, TimeUnit.SECONDS));
            int oldAuditSize = current == null ? 0 : current.audit.size();
            long previousVersion = current == null ? -1 : current.work.version();
            Change<T> change = action.apply(current);
            if (change.save()) {
                Ticket ticket = change.ticket();
                if (previousVersion != ticket.work.version()) {
                    transaction.set(firestore.collection("ticketEvents").document(id + "-" + ticket.work.version()),
                        Map.of("body", mapper.writeValueAsString(ticket.event), "expiresAt", expiry(ticket.receivedAt)));
                }
                for (AuditLog entry : ticket.audit.subList(oldAuditSize, ticket.audit.size())) {
                    transaction.create(firestore.collection("auditLogs").document(), Map.of(
                        "body", mapper.writeValueAsString(entry), "timestamp", timestamp(entry.timestamp()),
                        "expiresAt", expiry(entry.timestamp())));
                }
                // Keep the current aggregate below Firestore's document size limit.
                trim(ticket.history, 150);
                trim(ticket.audit, 150);
                trim(ticket.processingAttempts, 60);
                trim(ticket.aiUsage, 60);
                transaction.set(ref, Map.of("body", mapper.writeValueAsString(ticket),
                    "updatedAt", timestamp(ticket.updatedAt),
                    "expiresAt", expiry(ticket.updatedAt)));
            }
            return change.result();
        }));
    }

    private static void trim(List<?> values, int limit) {
        if (values.size() > limit) {
            values.subList(0, values.size() - limit).clear();
        }
    }

    @Override
    public Ticket find(String id) { return decode(await(firestore.collection("tickets").document(id).get())); }

    @Override
    public List<Ticket> list(Instant since) {
        return await(firestore.collection("tickets").whereGreaterThanOrEqualTo("updatedAt", timestamp(since))
            .orderBy("updatedAt", Query.Direction.DESCENDING).get()).getDocuments().stream().map(this::decode).toList();
    }

    @Override
    public List<AuditLog> audit(Instant since) {
        return await(firestore.collection("auditLogs").whereGreaterThanOrEqualTo("timestamp", timestamp(since))
            .orderBy("timestamp", Query.Direction.DESCENDING).get()).getDocuments().stream()
            .map(document -> decode(document, AuditLog.class)).toList();
    }

    @Override
    public OperationalSettings settings() {
        return decode(await(settingsDocument().get()), OperationalSettings.class);
    }

    @Override
    public void saveSettings(OperationalSettings settings) {
        try {
            await(settingsDocument().set(Map.of("body", mapper.writeValueAsString(settings))));
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Could not encode operational settings", exception);
        }
    }

    private DocumentReference settingsDocument() {
        return firestore.collection("applicationConfiguration").document("operations");
    }

    private Ticket decode(DocumentSnapshot document) { return decode(document, Ticket.class); }

    private <T> T decode(DocumentSnapshot document, Class<T> type) {
        try {
            return document.exists() ? mapper.readValue(document.getString("body"), type) : null;
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Could not decode automation record", exception);
        }
    }

    private Timestamp expiry(Instant instant) {
        return timestamp(instant.plus(Duration.ofDays(retentionDays)));
    }

    private static Timestamp timestamp(Instant instant) {
        return Timestamp.ofTimeSecondsAndNanos(instant.getEpochSecond(), instant.getNano());
    }

    private static <T> T await(Future<T> future) {
        try {
            return future.get(25, TimeUnit.SECONDS);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Automation storage interrupted", exception);
        } catch (ExecutionException exception) {
            if (exception.getCause() instanceof RuntimeException cause) {
                throw cause;
            }
            throw new IllegalStateException("Automation storage unavailable", exception);
        } catch (TimeoutException exception) {
            throw new IllegalStateException("Automation storage timed out", exception);
        }
    }

    @PreDestroy
    public void close() throws Exception { firestore.close(); }
}
