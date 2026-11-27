package com.wso.automation.service;

import com.wso.automation.config.Settings;
import com.wso.automation.dto.Views.*;
import com.wso.automation.exception.ApiException;
import com.wso.automation.mapper.TicketViews;
import com.wso.automation.model.Records.*;
import com.wso.automation.model.Status;
import com.wso.automation.repository.TicketStore;
import java.time.*;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

@Service
public class TicketQueries {
    private final TicketStore store;
    private final Settings settings;

    public TicketQueries(TicketStore store, Settings settings) {
        this.store = store;
        this.settings = settings;
    }

    public List<Ticket> recent() { return store.list(Instant.now().minus(Duration.ofDays(settings.retentionDays()))); }

    public Ticket find(String id) {
        Ticket ticket = store.find(id);
        if (ticket == null || ticket.updatedAt.isBefore(Instant.now().minus(Duration.ofDays(settings.retentionDays())))) {
            throw new ApiException(HttpStatus.NOT_FOUND, "Ticket not found");
        }
        return ticket;
    }

    public List<Ticket> filtered(TicketFilter filter) {
        checkDateRange(filter.from(), filter.to());
        Comparator<Ticket> comparator = switch (Objects.toString(filter.sort(), "updatedAt,desc")) {
            case "updatedAt,desc" -> Comparator.<Ticket, Instant>comparing(ticket -> ticket.updatedAt).reversed();
            case "updatedAt,asc" -> Comparator.comparing(ticket -> ticket.updatedAt);
            case "receivedAt,desc" -> Comparator.<Ticket, Instant>comparing(ticket -> ticket.receivedAt).reversed();
            case "receivedAt,asc" -> Comparator.comparing(ticket -> ticket.receivedAt);
            case "number,asc" -> Comparator.comparing(ticket -> ticket.event.number());
            case "number,desc" -> Comparator.<Ticket, String>comparing(ticket -> ticket.event.number()).reversed();
            default -> throw new ApiException(HttpStatus.BAD_REQUEST, "Unsupported ticket sort");
        };
        return recent().stream()
            .filter(ticket -> contains(ticket.event.number(), filter.number()))
            .filter(ticket -> filter.status() == null || ticket.status == filter.status())
            .filter(ticket -> filter.role() == null || TicketViews.role(ticket) == filter.role())
            .filter(ticket -> filter.environment() == null || filter.environment().isBlank()
                || filter.environment().equals(ticket.event.environment()))
            .filter(ticket -> filter.category() == null || TicketViews.category(ticket) == filter.category())
            .filter(ticket -> within(ticket.receivedAt, filter.from(), filter.to()))
            .sorted(comparator.thenComparing(ticket -> ticket.work.id())).toList();
    }

    public ApplicationConfiguration configuration() {
        OperationalSettings saved = store.settings();
        long target = saved == null ? settings.processingTarget().toSeconds() : saved.processingTargetSeconds();
        return new ApplicationConfiguration(settings.mode(), settings.approvalsEnabled(), target);
    }

    public ApplicationConfiguration updateTarget(long seconds, String actor) {
        store.saveSettings(new OperationalSettings(seconds, Instant.now(), actor));
        org.slf4j.LoggerFactory.getLogger(TicketQueries.class)
            .info("Operational processing target changed actor={} targetSeconds={}", actor, seconds);
        return new ApplicationConfiguration(settings.mode(), settings.approvalsEnabled(), seconds);
    }

    public Summary summary() {
        List<Ticket> tickets = recent();
        long average = (long) tickets.stream().filter(TicketQueries::completed)
            .map(TicketViews::seconds).filter(Objects::nonNull).mapToLong(Long::longValue).average().orElse(0);
        return new Summary(tickets.size(), tickets.stream().filter(ticket ->
                ticket.status == Status.RECEIVED || ticket.status == Status.QUEUED || ticket.status == Status.RETRY_PENDING).count(),
            tickets.stream().filter(ticket -> ticket.status.processing()).count(),
            tickets.stream().filter(TicketQueries::completed).count(), count(tickets, Status.MANUAL_REVIEW),
            count(tickets, Status.FAILED), average, configuration().processingTargetSeconds(), settings.approvalsEnabled(), settings.mode());
    }

    private static boolean completed(Ticket ticket) {
        return ticket.status == Status.COMPLETED || ticket.approval != null;
    }

    private static long count(List<Ticket> tickets, Status status) {
        return tickets.stream().filter(ticket -> ticket.status == status).count();
    }

    public List<AuditLog> audit(AuditFilter filter) {
        checkDateRange(filter.from(), filter.to());
        Instant cutoff = Instant.now().minus(Duration.ofDays(settings.retentionDays()));
        Instant since = filter.from() != null && filter.from().isAfter(cutoff) ? filter.from() : cutoff;
        return store.audit(since).stream()
            .filter(entry -> contains(entry.number(), filter.query()) || contains(entry.actor(), filter.query())
                || contains(entry.correlationId().toString(), filter.query()))
            .filter(entry -> contains(entry.action(), filter.action()))
            .filter(entry -> filter.status() == null || entry.newStatus() == filter.status())
            .filter(entry -> within(entry.timestamp(), filter.from(), filter.to()))
            .sorted(Comparator.comparing(AuditLog::timestamp).reversed()).toList();
    }

    public static <T> Page<T> page(List<T> entries, int page, int size) {
        if (page < 0 || size < 1 || size > 100) { throw new ApiException(HttpStatus.BAD_REQUEST, "Invalid pagination"); }
        int start = (int) Math.min((long) page * size, entries.size());
        return new Page<>(entries.subList(start, Math.min(start + size, entries.size())), entries.size(), page, size);
    }

    private static boolean contains(String value, String query) {
        return query == null || value.toLowerCase(Locale.ROOT).contains(query.strip().toLowerCase(Locale.ROOT));
    }

    private static boolean within(Instant instant, Instant from, Instant to) {
        return (from == null || !instant.isBefore(from)) && (to == null || instant.isBefore(to));
    }

    private static void checkDateRange(Instant from, Instant to) {
        if (from != null && to != null && !from.isBefore(to)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Invalid date range");
        }
    }
}
