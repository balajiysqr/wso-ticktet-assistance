package com.wso.automation.integration.ai;

import com.wso.automation.model.Records.*;
import java.util.List;

public interface Intelligence {
    Result<AIAnalysis> classify(TicketEvent event, int attempt);
    Result<Interpretation> interpret(List<RuleEvaluation> rules, List<InvestigationEvidence> evidence);
    Result<Recommendation> recommend(List<RuleEvaluation> rules, List<InvestigationEvidence> evidence, Interpretation findings);

    record Interpretation(String summary, List<String> evidenceReferences) {}
    record Result<T>(T value, AiUsage usage) {}
    class InvalidOutput extends RuntimeException {
        public InvalidOutput() { super("AI response failed validation"); }
    }
}
