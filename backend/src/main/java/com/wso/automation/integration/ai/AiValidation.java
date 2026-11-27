package com.wso.automation.integration.ai;

import com.wso.automation.integration.ai.Intelligence.*;
import com.wso.automation.model.Records.*;
import java.util.*;

public final class AiValidation {
    private AiValidation() {}

    public static AIAnalysis classification(AIAnalysis result, String environment) {
        if (result == null || result.issueCategory() == null || result.role() == null
            || !Objects.equals(environment, result.environment())
            || result.investigationRequired() != (result.issueCategory() == Category.EXISTING_FAILURE)) {
            throw new InvalidOutput();
        }
        strings(result.missingInformation(), 10, 200);
        return result;
    }

    public static Interpretation interpretation(Interpretation result, List<InvestigationEvidence> evidence) {
        if (result == null) { throw new InvalidOutput(); }
        text(result.summary(), 1200);
        references(result.evidenceReferences(), evidence);
        return result;
    }

    public static Recommendation recommendation(Recommendation result, List<InvestigationEvidence> evidence,
                                                List<RuleEvaluation> evaluations) {
        if (result == null || result.rootCause() != null) { throw new InvalidOutput(); }
        text(result.findingSummary(), 1400);
        text(result.nextAction(), 800);
        references(result.evidenceReferences(), evidence);
        strings(result.missingInformation(), 10, 200);
        List<String> missing = new ArrayList<>(result.missingInformation());
        evaluations.stream().filter(rule -> rule.result() == Outcome.INSUFFICIENT)
            .map(RuleEvaluation::requiredEvidence).filter(value -> !missing.contains(value)).forEach(missing::add);
        return new Recommendation(result.findingSummary(), null, result.evidenceReferences(), result.nextAction(),
            missing.stream().distinct().toList(), result.manualReview() || !missing.isEmpty());
    }

    private static void references(List<String> ids, List<InvestigationEvidence> evidence) {
        strings(ids, 40, 100);
        Set<String> available = new HashSet<>(evidence.stream().map(InvestigationEvidence::reference).toList());
        if (!available.containsAll(ids)) { throw new InvalidOutput(); }
    }

    private static void strings(List<String> values, int count, int size) {
        if (values == null || values.size() > count) { throw new InvalidOutput(); }
        values.forEach(value -> text(value, size));
    }

    private static void text(String value, int size) {
        if (value == null || value.isBlank() || value.length() > size) { throw new InvalidOutput(); }
    }
}
