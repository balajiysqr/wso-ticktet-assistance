package com.wso.automation.mapper;

import com.wso.automation.dto.Views.*;
import com.wso.automation.model.Records.*;
import com.wso.automation.model.Status;
import java.time.*;
import java.util.List;

public final class TicketViews {
    private TicketViews() {}

    public static Row row(Ticket ticket) {
        return new Row(ticket.work.id(), ticket.event.number(), role(ticket), ticket.event.environment(),
            category(ticket), ticket.status, ticket.receivedAt, seconds(ticket), ticket.updatedAt);
    }

    public static Detail detail(Ticket ticket, boolean operator) {
        var event = ticket.event;
        // Free-text descriptions can contain additional identities and are suppressed for viewers.
        Original original = new Original(event.number(), event.environment(),
            operator ? event.shortDescription() : "[restricted]", operator ? event.description() : "[restricted]",
            event.affectedUser() == null || event.affectedUser().isBlank() ? null : "[masked]",
            event.assignmentGroup(), event.createdAt(), event.updatedAt(), event.version());
        return new Detail(row(ticket), original, ticket.analysis, ticket.investigation, ticket.recommendation,
            List.copyOf(ticket.history), List.copyOf(ticket.audit), List.copyOf(ticket.processingAttempts),
            List.copyOf(ticket.aiUsage), ticket.error, operator && ticket.status == Status.FAILED);
    }

    public static Long seconds(Ticket ticket) {
        return ticket.processingStarted == null || ticket.processingFinished == null ? null
            : Duration.between(ticket.processingStarted, ticket.processingFinished).toSeconds();
    }

    public static Role role(Ticket ticket) { return ticket.analysis == null ? Role.UNKNOWN : ticket.analysis.role(); }
    public static Category category(Ticket ticket) {
        return ticket.analysis == null ? Category.UNKNOWN : ticket.analysis.issueCategory();
    }
}
