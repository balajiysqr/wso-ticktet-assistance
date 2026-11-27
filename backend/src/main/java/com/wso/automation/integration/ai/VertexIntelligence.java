package com.wso.automation.integration.ai;

import com.fasterxml.jackson.databind.*;
import com.google.cloud.vertexai.VertexAI;
import com.wso.automation.config.Settings;
import com.wso.automation.model.Records.*;
import jakarta.annotation.PreDestroy;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.regex.Pattern;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.vertexai.gemini.*;
import org.springframework.context.annotation.Primary;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.core.io.ResourceLoader;
import org.springframework.retry.support.RetryTemplate;
import org.springframework.stereotype.Component;

@Component
@Primary
@ConditionalOnExpression("${wso.live:false} or ${wso.use-vertex-locally:false}")
public class VertexIntelligence implements Intelligence {
    private static final Pattern EMAIL = Pattern.compile("[\\w.+-]+@[\\w.-]+\\.[a-zA-Z]{2,}");
    private static final Pattern PHONE = Pattern.compile("(?<!\\w)\\+?\\d[\\d ().-]{7,}\\d(?!\\w)");
    private static final Pattern URL = Pattern.compile("(?i)https?://\\S+");
    private static final Map<String, String> MISSING = Map.of("ROLE", "Affected role", "SYMPTOM", "Reported access failure details");
    private final Settings settings;
    private final ObjectMapper mapper;
    private final VertexAI vertex;
    private final ChatClient client;
    private final Map<String, String> prompts;

    public VertexIntelligence(Settings settings, ObjectMapper mapper, ResourceLoader resources) throws IOException {
        this.settings = settings;
        this.mapper = mapper;
        Map<String, String> loaded = new HashMap<>();
        for (String stage : List.of("classification", "interpretation", "recommendation")) {
            try (var input = resources.getResource(settings.promptDirectory().replaceAll("/$", "")
                + "/" + stage + ".txt").getInputStream()) {
                loaded.put(stage, new String(input.readAllBytes(), StandardCharsets.UTF_8));
            }
        }
        prompts = Map.copyOf(loaded);
        vertex = new VertexAI(settings.project(), settings.vertexLocation());
        client = ChatClient.create(VertexAiGeminiChatModel.builder().vertexAI(vertex)
            .defaultOptions(VertexAiGeminiChatOptions.builder().model(settings.model()).temperature(0.0)
                .maxOutputTokens(1024).responseMimeType("application/json").build())
            .retryTemplate(RetryTemplate.builder().maxAttempts(1).build()).build());
    }

    record Classification(Category issueCategory, Role role, List<String> missingCodes, boolean uncertain) {}
    enum Finding { VERIFIED_INCONSISTENCY, NO_VERIFIED_INCONSISTENCY, MORE_EVIDENCE_NEEDED }
    record InterpretationOutput(Finding finding, List<String> evidenceReferences) {}
    enum NextAction { REVIEW_ROSTER, VERIFY_REPORTED_FAILURE, REQUEST_MISSING_EVIDENCE }
    record RecommendationOutput(NextAction action, List<String> evidenceReferences, boolean manualReview) {}

    @Override
    public Result<AIAnalysis> classify(TicketEvent event, int attempt) {
        Result<Classification> result = request("classification", Map.of(
            "shortDescription", minimize(event.shortDescription(), event.affectedUser()),
            "description", minimize(event.description(), event.affectedUser())), Classification.class);
        Classification value = result.value();
        if (value.issueCategory() == null || value.role() == null || value.missingCodes().size() > MISSING.size()
            || value.missingCodes().stream().anyMatch(code -> code == null || !MISSING.containsKey(code))) {
            throw new InvalidOutput();
        }
        return new Result<>(new AIAnalysis(value.issueCategory(), value.role(), event.environment(),
            value.missingCodes().stream().distinct().map(MISSING::get).toList(),
            value.issueCategory() == Category.EXISTING_FAILURE, value.uncertain()), result.usage());
    }

    @Override
    public Result<Interpretation> interpret(List<RuleEvaluation> rules, List<InvestigationEvidence> evidence) {
        Result<InterpretationOutput> result = request("interpretation", Map.of("rules", rules, "evidence", evidence),
            InterpretationOutput.class);
        InterpretationOutput answer = result.value();
        boolean inconsistency = has(rules, Outcome.INCONSISTENT);
        boolean insufficient = has(rules, Outcome.INSUFFICIENT);
        Finding expected = inconsistency ? Finding.VERIFIED_INCONSISTENCY
            : insufficient ? Finding.MORE_EVIDENCE_NEEDED : Finding.NO_VERIFIED_INCONSISTENCY;
        if (answer.finding() != expected) { throw new InvalidOutput(); }
        String summary = switch (expected) {
            case VERIFIED_INCONSISTENCY -> "Approved rules identified a roster inconsistency. Its effect on user access is unconfirmed.";
            case MORE_EVIDENCE_NEEDED -> "Required evidence was incomplete. The investigation did not verify a roster inconsistency.";
            case NO_VERIFIED_INCONSISTENCY -> "The collected evidence did not confirm a roster inconsistency.";
        };
        return new Result<>(new Interpretation(summary, answer.evidenceReferences()), result.usage());
    }

    @Override
    public Result<Recommendation> recommend(List<RuleEvaluation> rules, List<InvestigationEvidence> evidence, Interpretation findings) {
        Result<RecommendationOutput> result = request("recommendation", Map.of("rules", rules, "evidence", evidence,
            "findings", findings), RecommendationOutput.class);
        RecommendationOutput answer = result.value();
        boolean insufficient = has(rules, Outcome.INSUFFICIENT);
        if (answer.action() == null
            || (answer.action() == NextAction.REVIEW_ROSTER && !has(rules, Outcome.INCONSISTENT))
            || (answer.action() == NextAction.REQUEST_MISSING_EVIDENCE && !insufficient)) {
            throw new InvalidOutput();
        }
        String action = switch (answer.action()) {
            case REVIEW_ROSTER -> "Ask the roster owner to review the evidence and verify the reported access failure.";
            case VERIFY_REPORTED_FAILURE -> "Verify the reported failure with the support team.";
            case REQUEST_MISSING_EVIDENCE -> "Request the evidence listed under unmet rule requirements.";
        };
        return new Result<>(new Recommendation(findings.summary(), null, answer.evidenceReferences(), action,
            List.of(), answer.manualReview() || insufficient), result.usage());
    }

    private <T> Result<T> request(String stage, Object data, Class<T> type) {
        String payload;
        try {
            payload = mapper.writeValueAsString(data);
        } catch (IOException exception) {
            throw new IllegalStateException("Cannot encode AI request", exception);
        }
        ChatResponse response = client.prompt(new Prompt(List.of(new SystemMessage(prompts.get(stage)), new UserMessage(payload)))).call().chatResponse();
        if (response == null || response.getResult() == null || response.getResult().getOutput().getText() == null) {
            throw new InvalidOutput();
        }
        String body = response.getResult().getOutput().getText();
        if (body.length() > 12_000) { throw new InvalidOutput(); }
        try {
            T parsed = mapper.readerFor(type)
                .with(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, DeserializationFeature.FAIL_ON_TRAILING_TOKENS,
                    DeserializationFeature.FAIL_ON_MISSING_CREATOR_PROPERTIES, DeserializationFeature.FAIL_ON_NULL_CREATOR_PROPERTIES,
                    DeserializationFeature.FAIL_ON_NULL_FOR_PRIMITIVES, DeserializationFeature.FAIL_ON_NUMBERS_FOR_ENUMS)
                .with(com.fasterxml.jackson.core.JsonParser.Feature.STRICT_DUPLICATE_DETECTION)
                .readValue(body);
            if (parsed == null) { throw new InvalidOutput(); }
            var usage = response.getMetadata().getUsage();
            return new Result<>(parsed, new AiUsage(stage, settings.model(), settings.promptVersion(),
                usage == null || usage.getPromptTokens() == null ? 0 : usage.getPromptTokens(),
                usage == null || usage.getCompletionTokens() == null ? 0 : usage.getCompletionTokens()));
        } catch (IOException exception) {
            throw new InvalidOutput();
        }
    }

    private static boolean has(List<RuleEvaluation> rules, Outcome outcome) {
        return rules.stream().anyMatch(rule -> rule.result() == outcome);
    }

    static String minimize(String text, String identity) {
        String value = Objects.toString(text, "");
        if (identity != null && !identity.isBlank()) {
            value = Pattern.compile(Pattern.quote(identity), Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE)
                .matcher(value).replaceAll("[identity]");
        }
        value = URL.matcher(value).replaceAll("[link]");
        value = EMAIL.matcher(value).replaceAll("[email]");
        value = PHONE.matcher(value).replaceAll("[number]");
        return value.substring(0, Math.min(2200, value.length()));
    }

    @PreDestroy
    void close() { vertex.close(); }
}
