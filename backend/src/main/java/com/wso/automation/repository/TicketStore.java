package com.wso.automation.repository;

import com.wso.automation.model.Records.AuditLog;
import com.wso.automation.model.Records.Ticket;
import com.wso.automation.model.Records.OperationalSettings;
import java.time.Instant;
import java.util.List;
import java.util.function.Function;

public interface TicketStore {
    <T> T update(String id, Function<Ticket, Change<T>> action);
    Ticket find(String id);
    List<Ticket> list(Instant since);
    OperationalSettings settings();
    void saveSettings(OperationalSettings settings);

    default List<AuditLog> audit(Instant since) {
        return list(since).stream().flatMap(ticket -> ticket.audit.stream())
            .filter(entry -> !entry.timestamp().isBefore(since)).toList();
    }

    record Change<T>(Ticket ticket, T result, boolean save) {
        public static <T> Change<T> save(Ticket ticket, T result) { return new Change<>(ticket, result, true); }
        public static <T> Change<T> unchanged(T result) { return new Change<>(null, result, false); }
    }
}
