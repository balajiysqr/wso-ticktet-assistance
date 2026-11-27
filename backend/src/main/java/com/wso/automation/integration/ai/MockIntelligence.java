package com.wso.automation.integration.ai;

import com.wso.automation.config.Settings;
import com.wso.automation.model.Records.*;
import java.util.*;
import org.springframework.stereotype.Component;

@Component
public class MockIntelligence implements Intelligence {
    private final Settings settings;

    public MockIntelligence(Settings settings) { this.settings = settings; }

    @Override
    public Result<AIAnalysis> classify(TicketEvent event, int attempt) {
        if ("demo-timeout".equals(event.affectedUser()) && attempt == 1) {
            throw new IllegalStateException("Synthetic AI timeout");
        }
        String text = (event.shortDescription() + " " + event.description()).toLowerCase(Locale.ROOT);
        Category category = text.contains("role elevation") ? Category.ROLE_ELEVATION
            : text.contains("new access") ? Category.NEW_ACCESS
            : text.contains("access denied") ? Category.EXISTING_FAILURE
            : text.contains("printer") ? Category.UNSUPPORTED : Category.UNKNOWN;
        Role role = text.contains("supervisor") ? Role.SUPERVISOR : text.contains("agent") ? Role.AGENT : Role.UNKNOWN;
        List<String> missing = new ArrayList<>();
        if (event.affectedUser() == null || event.affectedUser().isBlank()) { missing.add("Affected identity"); }
        if (role == Role.UNKNOWN) { missing.add("Affected role"); }
        return result("classification", new AIAnalysis(category, role, event.environment(), missing,
            category == Category.EXISTING_FAILURE, category == Category.UNKNOWN));
    }

    @Override
    public Result<Interpretation> interpret(List<RuleEvaluation> rules, List<InvestigationEvidence> evidence) {
        List<String> refs = rules.stream().filter(rule -> rule.result() == Outcome.INCONSISTENT)
            .flatMap(rule -> rule.evidenceReferences().stream()).distinct().toList();
        return result("interpretation", new Interpretation(refs.isEmpty()
            ? "The collected evidence did not confirm a roster inconsistency."
            : "Approved rules identified a roster inconsistency. Its impact on actual access is unconfirmed.", refs));
    }

    @Override
    public Result<Recommendation> recommend(List<RuleEvaluation> rules, List<InvestigationEvidence> evidence, Interpretation findings) {
        List<String> missing = rules.stream().filter(rule -> rule.result() == Outcome.INSUFFICIENT)
            .map(RuleEvaluation::requiredEvidence).distinct().toList();
        return result("recommendation", new Recommendation(findings.summary(), null, findings.evidenceReferences(),
            findings.evidenceReferences().isEmpty() ? "Verify the reported failure with the support team."
                : "Ask the roster owner to review the documented inconsistency and verify the reported access failure.",
            missing, !missing.isEmpty()));
    }

    private <T> Result<T> result(String stage, T value) {
        return new Result<>(value, new AiUsage(stage, "mock", settings.promptVersion(), 0, 0));
    }
}
