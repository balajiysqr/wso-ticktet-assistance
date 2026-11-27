package com.wso.automation.model;

import jakarta.validation.constraints.*;
import java.time.Instant;
import java.util.*;

public final class Records {
    private Records() {}

    public enum Role { SUPERVISOR, AGENT, UNKNOWN }
    public enum Category { EXISTING_FAILURE, NEW_ACCESS, ROLE_ELEVATION, UNSUPPORTED, UNKNOWN }
    public enum Outcome { PASS, INCONSISTENT, INSUFFICIENT, NOT_APPLICABLE }

    public record TicketEvent(
        @NotBlank @Pattern(regexp = "[a-zA-Z0-9_-]{1,80}") String sourceId,
        @NotBlank @Pattern(regexp = "[a-zA-Z0-9_-]{1,40}") String number,
        @Size(max = 300) String shortDescription, @Size(max = 8000) String description,
        @Size(max = 128) String affectedUser, @Size(max = 100) String assignmentGroup,
        @Size(max = 40) String environment, Instant createdAt, @NotNull Instant updatedAt,
        @NotNull @PositiveOrZero Long version
    ) {}

    public record Work(@Pattern(regexp = "[a-zA-Z0-9_-]{1,80}") @NotNull String id,
        @PositiveOrZero long version, @PositiveOrZero int generation, @NotNull UUID correlationId) {}
    public record TicketProcessingHistory(Instant timestamp, Status previousStatus, Status newStatus) {}
    public record AuditLog(Instant timestamp, String number, String action, String actor, Status previousStatus,
        Status newStatus, String result, UUID correlationId) {}
    public record ProcessingAttempt(int number, Instant started, Instant finished, String result) {}
    public record AIAnalysis(Category issueCategory, Role role, String environment, List<String> missingInformation,
        boolean investigationRequired, boolean uncertain) {}
    public record InvestigationEvidence(String reference, String kind, String environment, boolean identityMatches,
        Boolean active, boolean authoritative) {}
    public record RuleEvaluation(String id, String name, String description, Role role, String environment,
        String requiredEvidence, Outcome result, String severity, String recommendation, List<String> evidenceReferences) {}
    public record Investigation(Instant date, String ruleVersion, List<InvestigationEvidence> evidence,
        List<RuleEvaluation> rules, String aiInterpretation, boolean verifiedDefect) {}
    public record Recommendation(String findingSummary, String rootCause, List<String> evidenceReferences,
        String nextAction, List<String> missingInformation, boolean manualReview) {}
    public record AiUsage(String stage, String model, String promptVersion, long inputTokens, long outputTokens) {}
    public record ApprovalRequest(UUID id, Instant expires, String proposedCorrection, long expectedVersion,
        String existingValue, String proposedValue, String approver, String decision) {}
    public record ApplicationConfiguration(String mode, boolean approvalsEnabled, long processingTargetSeconds) {}
    public record OperationalSettings(long processingTargetSeconds, Instant updatedAt, String updatedBy) {}

    public static final class Ticket {
        public TicketEvent event;
        public Work work;
        public Status status;
        public Instant receivedAt;
        public Instant updatedAt;
        public Instant processingStarted;
        public Instant processingFinished;
        public Instant leaseUntil;
        public UUID lease;
        public Instant retryAfter;
        public int attempts;
        public String error;
        public AIAnalysis analysis;
        public Investigation investigation;
        public Recommendation recommendation;
        public ApprovalRequest approval;
        public final List<TicketProcessingHistory> history = new ArrayList<>();
        public final List<AuditLog> audit = new ArrayList<>();
        public final List<ProcessingAttempt> processingAttempts = new ArrayList<>();
        public final List<AiUsage> aiUsage = new ArrayList<>();

        public static Ticket accept(TicketEvent event, Ticket previous, Instant now) {
            Ticket ticket = new Ticket();
            ticket.event = event;
            ticket.work = new Work(event.sourceId(), event.version(), 0, UUID.randomUUID());
            ticket.receivedAt = now;
            if (previous != null) {
                ticket.audit.addAll(previous.audit);
                ticket.history.addAll(previous.history);
                if (previous.approval != null && previous.status == Status.AWAITING_APPROVAL) {
                    ticket.audit.add(new AuditLog(now, event.number(), "APPROVAL_SUPERSEDED", "servicenow",
                        previous.status, Status.RECEIVED, "Source version changed", previous.work.correlationId()));
                }
            }
            ticket.transition(Status.RECEIVED, "servicenow", now);
            ticket.transition(Status.QUEUED, "servicenow", now);
            return ticket;
        }

        public void transition(Status next, String actor, Instant now) {
            if (status != null && !status.allows(next)) {
                throw new IllegalStateException("Invalid transition from " + status + " to " + next);
            }
            history.add(new TicketProcessingHistory(now, status, next));
            audit.add(new AuditLog(now, event.number(), "STATUS_CHANGED", actor, status, next, "SUCCESS", work.correlationId()));
            status = next;
            updatedAt = now;
        }

        public void finishAttempt(Instant now, String result) {
            if (!processingAttempts.isEmpty()) {
                int index = processingAttempts.size() - 1;
                ProcessingAttempt attempt = processingAttempts.get(index);
                if (attempt.finished() == null) {
                    processingAttempts.set(index, new ProcessingAttempt(attempt.number(), attempt.started(), now, result));
                }
            }
        }
    }
}
