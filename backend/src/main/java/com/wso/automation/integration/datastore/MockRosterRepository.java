package com.wso.automation.integration.datastore;

import com.wso.automation.model.Records.*;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Repository;

@Repository
@ConditionalOnProperty(name = "wso.mode", havingValue = "local")
public class MockRosterRepository implements RosterRepository {
    private final Set<String> simulatedFailures = ConcurrentHashMap.newKeySet();

    @Override
    public List<InvestigationEvidence> lookup(String identity, String environment, Role role) {
        if ("demo-datastore-timeout".equals(identity) && simulatedFailures.add(identity)) {
            throw new IllegalStateException("Synthetic Datastore outage");
        }
        int suffix = identity.hashCode();
        String kind = role == Role.SUPERVISOR ? "SupervisorRosterMockModelNew" : "AgentRosterMockModel";
        return switch (identity) {
            case "demo-supervisor", "demo-agent", "demo-datastore-timeout", "demo-timeout" ->
                List.of(new InvestigationEvidence("demo-" + suffix, kind, environment, true, true, true));
            case "demo-mapping" ->
                List.of(new InvestigationEvidence("demo-" + suffix, kind, environment, false, true, true));
            default -> List.of();
        };
    }
}
