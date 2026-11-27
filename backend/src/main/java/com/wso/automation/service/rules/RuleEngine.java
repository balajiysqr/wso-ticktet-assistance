package com.wso.automation.service.rules;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.wso.automation.config.Settings;
import com.wso.automation.model.Records.*;
import java.io.IOException;
import java.util.*;
import org.springframework.core.io.ResourceLoader;
import org.springframework.stereotype.Service;

@Service
public class RuleEngine {
    enum Check { IDENTITY, REQUIRED_RECORD, ACTIVE, ENVIRONMENT, DUPLICATE, AUTHORITATIVE, MISSING_INFORMATION }
    record Definition(String id, String name, String description, Role role, String environment, Check check, List<String> requiredKinds,
        String requiredEvidence, String severity, String recommendation) {}
    record Policy(String version, boolean demo, List<Definition> rules) {}

    private final Policy policy;

    public RuleEngine(Settings settings, ResourceLoader resources, ObjectMapper mapper) throws IOException {
        try (var input = resources.getResource(settings.rulesResource()).getInputStream()) {
            policy = mapper.readValue(input, Policy.class);
        }
        if ((!settings.local() && policy.demo()) || policy.version().isBlank() || policy.rules().isEmpty()
            || policy.rules().stream().map(Definition::id).distinct().count() != policy.rules().size()) {
            throw new IllegalArgumentException("Invalid or unapproved rule policy");
        }
    }

    public String version() { return policy.version(); }

    public boolean covers(Role role, String environment) {
        return policy.rules().stream().anyMatch(rule -> applies(rule, role, environment));
    }

    public List<RuleEvaluation> evaluate(Role role, String environment, List<InvestigationEvidence> evidence) {
        return policy.rules().stream().filter(rule -> applies(rule, role, environment))
            .map(rule -> evaluate(rule, role, environment, evidence)).toList();
    }

    private static boolean applies(Definition rule, Role role, String environment) {
        return (rule.role() == null || rule.role() == role)
            && ("*".equals(rule.environment()) || environment.equals(rule.environment()));
    }

    private static RuleEvaluation evaluate(Definition rule, Role role, String environment, List<InvestigationEvidence> evidence) {
        List<InvestigationEvidence> relevant = evidence.stream()
            .filter(row -> rule.requiredKinds() == null || rule.requiredKinds().isEmpty() || rule.requiredKinds().contains(row.kind()))
            .toList();
        List<InvestigationEvidence> authoritative = relevant.stream().filter(InvestigationEvidence::authoritative).toList();
        List<InvestigationEvidence> subjects = switch (rule.check()) {
            case IDENTITY, ACTIVE, ENVIRONMENT, DUPLICATE, AUTHORITATIVE -> authoritative;
            case REQUIRED_RECORD, MISSING_INFORMATION -> relevant;
        };
        Outcome result = subjects.isEmpty() ? Outcome.INSUFFICIENT : switch (rule.check()) {
            case IDENTITY -> outcome(subjects.stream().allMatch(InvestigationEvidence::identityMatches));
            case ACTIVE -> subjects.stream().anyMatch(row -> Boolean.FALSE.equals(row.active())) ? Outcome.INCONSISTENT
                : subjects.stream().anyMatch(row -> row.active() == null) ? Outcome.INSUFFICIENT : Outcome.PASS;
            case ENVIRONMENT -> subjects.stream().anyMatch(row -> row.environment() != null && !environment.equals(row.environment()))
                ? Outcome.INCONSISTENT : subjects.stream().anyMatch(row -> row.environment() == null) ? Outcome.INSUFFICIENT : Outcome.PASS;
            case DUPLICATE -> outcome(subjects.size() == 1);
            case REQUIRED_RECORD, AUTHORITATIVE, MISSING_INFORMATION -> Outcome.PASS;
        };
        return new RuleEvaluation(rule.id(), rule.name(), rule.description(), role, environment, rule.requiredEvidence(),
            result, rule.severity(), rule.recommendation(), subjects.stream().map(InvestigationEvidence::reference).toList());
    }

    private static Outcome outcome(boolean valid) { return valid ? Outcome.PASS : Outcome.INCONSISTENT; }
}
