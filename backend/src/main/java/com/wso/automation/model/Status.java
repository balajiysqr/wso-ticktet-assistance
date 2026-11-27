package com.wso.automation.model;

import java.util.Set;

public enum Status {
    RECEIVED, QUEUED, AI_ANALYZING, INVESTIGATING, GENERATING_RECOMMENDATION, COMPLETED,
    MANUAL_REVIEW, EXCLUDED, RETRY_PENDING, FAILED, AWAITING_APPROVAL, APPROVED, REJECTED,
    APPROVAL_EXPIRED, CORRECTION_APPLIED, VERIFICATION_PENDING, VERIFIED;

    public boolean allows(Status next) {
        return switch (this) {
            case RECEIVED -> next == QUEUED;
            case QUEUED, RETRY_PENDING -> Set.of(AI_ANALYZING, FAILED).contains(next);
            case AI_ANALYZING -> Set.of(INVESTIGATING, MANUAL_REVIEW, EXCLUDED, RETRY_PENDING, FAILED).contains(next);
            case INVESTIGATING -> Set.of(GENERATING_RECOMMENDATION, MANUAL_REVIEW, RETRY_PENDING, FAILED).contains(next);
            case GENERATING_RECOMMENDATION -> Set.of(COMPLETED, MANUAL_REVIEW, RETRY_PENDING, FAILED).contains(next);
            case FAILED -> next == RETRY_PENDING;
            case COMPLETED -> next == AWAITING_APPROVAL;
            case AWAITING_APPROVAL -> Set.of(APPROVED, REJECTED, APPROVAL_EXPIRED).contains(next);
            case APPROVED -> next == CORRECTION_APPLIED;
            case CORRECTION_APPLIED -> next == VERIFICATION_PENDING;
            case VERIFICATION_PENDING -> next == VERIFIED;
            default -> false;
        };
    }

    public boolean processing() {
        return this == AI_ANALYZING || this == INVESTIGATING || this == GENERATING_RECOMMENDATION;
    }
}
