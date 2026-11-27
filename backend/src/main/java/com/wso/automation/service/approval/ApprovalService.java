package com.wso.automation.service.approval;

import static com.wso.automation.repository.TicketStore.Change.*;
import com.wso.automation.config.Settings;
import com.wso.automation.dto.Views.ApprovalView;
import com.wso.automation.exception.ApiException;
import com.wso.automation.model.Records.*;
import com.wso.automation.model.Status;
import com.wso.automation.repository.TicketStore;
import com.wso.automation.service.TicketQueries;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import java.time.*;
import java.util.*;

@Service
public class ApprovalService {
    private final Settings settings;
    private final TicketStore store;
    private final TicketQueries queries;
    private final ObjectProvider<CorrectionAdapter> adapter;

    public ApprovalService(Settings settings, TicketStore store, TicketQueries queries,
                           ObjectProvider<CorrectionAdapter> adapter) {
        this.settings = settings;
        this.store = store;
        this.queries = queries;
        this.adapter = adapter;
    }

    public List<ApprovalView> list() {
        if (!settings.approvalsEnabled()) { return List.of(); }
        return queries.recent().stream().filter(ticket -> ticket.approval != null)
            .map(ticket -> refresh(ticket.work.id(), ticket.approval.id())).toList();
    }

    public ApprovalView find(UUID id) {
        enabled();
        return refresh(ticketId(id), id);
    }

    public ApprovalView create(String id, String actor) {
        enabled();
        return store.update(id, ticket -> {
            if (ticket == null) { throw new ApiException(HttpStatus.NOT_FOUND, "Ticket not found"); }
            if (ticket.status != Status.COMPLETED || ticket.investigation == null || !ticket.investigation.verifiedDefect()
                || ticket.analysis.issueCategory() != Category.EXISTING_FAILURE
                || !"demo-mapping".equals(ticket.event.affectedUser())) {
                throw conflict("Only the verified synthetic mapping scenario supports a proposal");
            }
            Instant now = Instant.now();
            ticket.approval = new ApprovalRequest(UUID.randomUUID(), now.plus(Duration.ofMinutes(30)),
                "Restore the synthetic roster mapping", ticket.work.version(), "synthetic-mismatch",
                "synthetic-aligned", null, "PENDING");
            ticket.transition(Status.AWAITING_APPROVAL, actor, now);
            return save(ticket, view(ticket));
        });
    }

    public ApprovalView decide(UUID id, boolean approve, String actor) {
        enabled();
        ApprovalView result = store.update(ticketId(id), ticket -> {
            checkId(ticket, id);
            Instant now = Instant.now();
            if (ticket.status != Status.AWAITING_APPROVAL) { throw conflict("Approval is no longer pending"); }
            if (expire(ticket, now)) { return save(ticket, view(ticket)); }
            if (approve && !adapter.getObject().revalidate(ticket)) { throw conflict("Proposal requires revalidation"); }
            ticket.approval = decision(ticket.approval, actor, approve ? "APPROVED" : "REJECTED");
            ticket.transition(approve ? Status.APPROVED : Status.REJECTED, actor, now);
            if (approve) {
                adapter.getObject().apply(ticket);
                ticket.transition(Status.CORRECTION_APPLIED, "mock-correction", now);
                ticket.transition(Status.VERIFICATION_PENDING, "mock-correction", now);
                if (adapter.getObject().verifyAccess(ticket)) {
                    ticket.transition(Status.VERIFIED, "mock-verification", now);
                }
            }
            return save(ticket, view(ticket));
        });
        if (result.status() == Status.APPROVAL_EXPIRED) { throw conflict("Approval expired"); }
        return result;
    }

    private ApprovalView refresh(String ticketId, UUID id) {
        return store.update(ticketId, ticket -> {
            checkId(ticket, id);
            return expire(ticket, Instant.now()) ? save(ticket, view(ticket)) : unchanged(view(ticket));
        });
    }

    private static boolean expire(Ticket ticket, Instant now) {
        if (ticket.status == Status.AWAITING_APPROVAL && !ticket.approval.expires().isAfter(now)) {
            ticket.approval = decision(ticket.approval, null, "EXPIRED");
            ticket.transition(Status.APPROVAL_EXPIRED, "system", now);
            return true;
        }
        return false;
    }

    private static ApprovalRequest decision(ApprovalRequest request, String actor, String decision) {
        return new ApprovalRequest(request.id(), request.expires(), request.proposedCorrection(), request.expectedVersion(),
            request.existingValue(), request.proposedValue(), actor, decision);
    }

    private static ApprovalView view(Ticket ticket) {
        return new ApprovalView(ticket.work.id(), ticket.event.number(), ticket.status, ticket.approval,
            ticket.investigation == null ? List.of() : ticket.investigation.evidence());
    }

    private String ticketId(UUID id) {
        return queries.recent().stream().filter(ticket -> ticket.approval != null && ticket.approval.id().equals(id))
            .map(ticket -> ticket.work.id()).findFirst()
            .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Approval not found"));
    }

    private static void checkId(Ticket ticket, UUID id) {
        if (ticket == null || ticket.approval == null || !ticket.approval.id().equals(id)) {
            throw new ApiException(HttpStatus.NOT_FOUND, "Approval not found");
        }
    }

    private void enabled() {
        if (!settings.approvalsEnabled()) { throw new ApiException(HttpStatus.FORBIDDEN, "Approvals are disabled"); }
    }

    private static ApiException conflict(String message) { return new ApiException(HttpStatus.CONFLICT, message); }
}
