package com.wso.automation.dto;

import com.wso.automation.model.Records.*;
import com.wso.automation.model.Status;
import java.time.Instant;
import java.util.*;

public final class Views {
    private Views() {}

    public record Summary(long total, long queued, long processing, long completed, long manualReview,
        long failed, long averageProcessingSeconds, long targetSeconds, boolean approvalsEnabled, String mode) {}
    public record Row(String id, String number, Role role, String environment, Category category, Status status,
        Instant receivedAt, Long processingSeconds, Instant updatedAt) {}
    public record Original(String number, String environment, String shortDescription, String description,
        String affectedUser, String assignmentGroup, Instant createdAt, Instant updatedAt, long version) {}
    public record Detail(Row ticket, Original original, AIAnalysis analysis, Investigation investigation,
        Recommendation recommendation, List<TicketProcessingHistory> history, List<AuditLog> audit,
        List<ProcessingAttempt> attempts, List<AiUsage> aiUsage, String error, boolean canRetry) {}
    public record ApprovalView(String ticketId, String ticketNumber, Status status, ApprovalRequest approval,
        List<InvestigationEvidence> evidence) {}
    public record Page<T>(List<T> items, long total, int page, int size) {}
    public record TicketFilter(String number, Status status, Role role, String environment, Category category,
        Instant from, Instant to, String sort) {}
    public record AuditFilter(String query, String action, Status status, Instant from, Instant to) {}
    public record Account(String username, List<String> roles, String mode, boolean approvalsEnabled) {}
}
