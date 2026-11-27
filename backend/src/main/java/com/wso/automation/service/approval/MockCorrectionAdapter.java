package com.wso.automation.service.approval;

import com.wso.automation.model.Records.Ticket;
import com.wso.automation.model.Records.Outcome;
import com.wso.automation.integration.datastore.RosterRepository;
import com.wso.automation.service.rules.RuleEngine;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name = "wso.mode", havingValue = "local")
public class MockCorrectionAdapter implements CorrectionAdapter {
    private final RuleEngine policy;
    private final RosterRepository roster;

    public MockCorrectionAdapter(RuleEngine policy, RosterRepository roster) {
        this.policy = policy;
        this.roster = roster;
    }

    @Override
    public boolean revalidate(Ticket ticket) {
        if (!"demo-mapping".equals(ticket.event.affectedUser()) || ticket.investigation == null
            || !ticket.investigation.verifiedDefect() || ticket.approval.expectedVersion() != ticket.work.version()
            || !policy.version().equals(ticket.investigation.ruleVersion())
            || !"synthetic-mismatch".equals(ticket.approval.existingValue())
            || !"synthetic-aligned".equals(ticket.approval.proposedValue())) {
            return false;
        }
        var evidence = roster.lookup(ticket.event.affectedUser(), ticket.event.environment(), ticket.analysis.role());
        return evidence.equals(ticket.investigation.evidence())
            && policy.evaluate(ticket.analysis.role(), ticket.event.environment(), evidence).stream()
                .anyMatch(rule -> rule.id().equals("DEMO-01") && rule.result() == Outcome.INCONSISTENT);
    }

    @Override
    public void apply(Ticket ticket) {
        if (!revalidate(ticket)) { throw new IllegalStateException("Synthetic correction failed revalidation"); }
        // The synthetic value is represented by the persisted correction state; no external records are modified.
    }

    @Override
    public boolean verifyAccess(Ticket ticket) {
        return false; // Synthetic consistency cannot confirm actual user access.
    }
}
