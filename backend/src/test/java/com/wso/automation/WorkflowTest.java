package com.wso.automation;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.wso.automation.model.Records.TicketEvent;
import com.wso.automation.model.Records.Ticket;
import com.wso.automation.model.Records.Role;
import com.wso.automation.model.Records.Outcome;
import com.wso.automation.integration.datastore.RosterRepository;
import com.wso.automation.service.rules.RuleEngine;
import com.wso.automation.model.Status;
import com.wso.automation.repository.TicketStore;
import com.wso.automation.service.queue.TicketProcessor;
import java.time.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;
import static org.assertj.core.api.Assertions.*;
import static org.awaitility.Awaitility.await;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.httpBasic;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = {
    "wso.seed-demo=false", "wso.local-database=jdbc:h2:mem:workflow", "wso.max-attempts=1",
    "wso.local-dispatch-delay-ms=50"
})
@AutoConfigureMockMvc
class WorkflowTest {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired TicketStore store;
    @Autowired TicketProcessor processor;
    @Autowired RosterRepository roster;
    @Autowired RuleEngine rules;

    @Test
    void rejectsInvalidCredentialPayloadAndScope() throws Exception {
        mvc.perform(post("/api/v1/webhooks/servicenow").content("{}")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/webhooks/servicenow").header("X-WSO-Webhook-Secret", "local-webhook")
            .content("{\"extra\":true}")).andExpect(status().isBadRequest());
        TicketEvent outside = new TicketEvent("outside", "INC4", "Agent access denied", "", "demo-agent",
            "wrong-group", "UAT", Instant.EPOCH, Instant.now(), 1L);
        submit(outside).andExpect(status().isUnprocessableEntity());
        assertThat(store.find("outside")).isNull();
        mvc.perform(post("/internal/pubsub/tickets").with(httpBasic("operator", "local-operator")))
            .andExpect(status().isForbidden());
    }

    @Test
    void handlesDuplicatesAndOutOfOrderVersionsAndExportsTheCurrentResult() throws Exception {
        TicketEvent newest = event("versions", "INC222", "demo-mapping", "Agent access denied", 2);
        submit(newest).andExpect(status().isAccepted());
        awaitStatus("versions", Status.COMPLETED);
        var work = store.find("versions").work;
        submit(newest).andExpect(status().isAccepted());
        submit(event("versions", "INC222", "demo-agent", "Agent new access", 1)).andExpect(status().isAccepted());
        assertThat(processor.process(work)).isTrue();
        assertThat(store.find("versions").processingAttempts).hasSize(1);
        assertThat(store.find("versions").investigation.verifiedDefect()).isTrue();
        mvc.perform(get("/api/v1/tickets").param("number", "INC222").param("status", "COMPLETED")
                .param("from", "2025-01-01T00:00:00Z").with(httpBasic("viewer", "local-viewer")))
            .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(1));
        mvc.perform(get("/api/v1/tickets/versions").with(httpBasic("viewer", "local-viewer")))
            .andExpect(status().isOk()).andExpect(jsonPath("$.original.description").value("[restricted]"))
            .andExpect(jsonPath("$.original.affectedUser").value("[masked]"));
        mvc.perform(get("/api/v1/tickets/versions/investigation").with(httpBasic("viewer", "local-viewer")))
            .andExpect(status().isOk()).andExpect(jsonPath("$.verifiedDefect").value(true));
        mvc.perform(get("/api/v1/reports/export").param("format", "csv").param("number", "INC222")
                .with(httpBasic("viewer", "local-viewer")))
            .andExpect(status().isOk()).andExpect(content().string(org.hamcrest.Matchers.containsString("INC222")));
        mvc.perform(get("/api/v1/reports/export").param("format", "xlsx").param("number", "INC222")
                .with(httpBasic("viewer", "local-viewer")))
            .andExpect(status().isOk()).andExpect(header().string("Content-Disposition",
                org.hamcrest.Matchers.containsString("wso-tickets.xlsx")));
    }

    @Test
    void recoversFromExhaustedAttemptsWithoutBypassingAccessControls() throws Exception {
        submit(event("retry", "INC333", "demo-datastore-timeout", "Agent access denied", 1)).andExpect(status().isAccepted());
        awaitStatus("retry", Status.FAILED);
        var failed = store.find("retry");
        mvc.perform(post("/api/v1/tickets/retry/retry").with(httpBasic("viewer", "local-viewer")))
            .andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/tickets/retry/retry").with(httpBasic("operator", "local-operator")))
            .andExpect(status().isAccepted());
        awaitStatus("retry", Status.COMPLETED);
        assertThat(store.find("retry").work.generation()).isEqualTo(1);
        assertThat(processor.deadLetter(failed.work)).isTrue();
        assertThat(store.find("retry").status).isEqualTo(Status.COMPLETED);
    }

    @Test
    void missingEvidenceGoesToReviewAndNewAccessIsExcluded() throws Exception {
        submit(event("missing", "INC444", "no-roster", "Agent access denied", 1)).andExpect(status().isAccepted());
        submit(event("new-access", "INC555", "demo-agent", "Agent new access", 1)).andExpect(status().isAccepted());
        awaitStatus("missing", Status.MANUAL_REVIEW);
        awaitStatus("new-access", Status.EXCLUDED);
        assertThat(store.find("missing").investigation.verifiedDefect()).isFalse();
        assertThat(store.find("new-access").investigation).isNull();
    }

    @Test
    void correctionEndpointsAreDisabledByDefault() throws Exception {
        mvc.perform(get("/api/v1/approvals").with(httpBasic("viewer", "local-viewer")))
            .andExpect(status().isOk()).andExpect(content().json("[]"));
        mvc.perform(post("/api/v1/approvals/00000000-0000-0000-0000-000000000000/approve")
                .with(httpBasic("approver", "local-approver")))
            .andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/tickets")).andExpect(status().isUnauthorized());
    }

    @Test
    void administrationControlsThePersistedProcessingTarget() throws Exception {
        String body = "{\"processingTargetSeconds\":240}";
        mvc.perform(put("/api/v1/configuration").contentType("application/json").content(body)
            .with(httpBasic("operator", "local-operator"))).andExpect(status().isForbidden());
        mvc.perform(put("/api/v1/configuration").contentType("application/json").content(body)
            .with(httpBasic("admin", "local-admin"))).andExpect(status().isOk())
            .andExpect(jsonPath("$.processingTargetSeconds").value(240));
        mvc.perform(get("/api/v1/dashboard/summary").with(httpBasic("viewer", "local-viewer")))
            .andExpect(status().isOk()).andExpect(jsonPath("$.targetSeconds").value(240));
    }

    @Test
    void anActiveLeasePreventsRedeliveryAndDeadLetterFromChangingState() {
        var now = Instant.now();
        var held = store.update("leased", current -> {
            var ticket = Ticket.accept(event("leased", "INC999", "demo-agent", "Agent access denied", 1), null, now);
            ticket.transition(Status.AI_ANALYZING, "worker", now);
            ticket.lease = java.util.UUID.randomUUID();
            ticket.leaseUntil = now.plusSeconds(60);
            return TicketStore.Change.save(ticket, ticket.work);
        });
        assertThat(processor.process(held)).isFalse();
        assertThat(processor.deadLetter(held)).isFalse();
        assertThat(store.find("leased").status).isEqualTo(Status.AI_ANALYZING);
    }

    @Test
    void roleRosterAndRuleResultsDistinguishMissingEvidenceFromMismatch() {
        var supervisor = roster.lookup("demo-supervisor", "UAT", Role.SUPERVISOR);
        assertThat(supervisor).singleElement().satisfies(row ->
            assertThat(row.kind()).isEqualTo("SupervisorRosterMockModelNew"));
        assertThat(rules.evaluate(Role.SUPERVISOR, "UAT", supervisor))
            .allSatisfy(rule -> assertThat(rule.result()).isEqualTo(Outcome.PASS));

        var missing = roster.lookup("absent-identity", "UAT", Role.AGENT);
        assertThat(rules.evaluate(Role.AGENT, "UAT", missing))
            .allSatisfy(rule -> assertThat(rule.result()).isEqualTo(Outcome.INSUFFICIENT));

        var mismatch = roster.lookup("demo-mapping", "UAT", Role.AGENT);
        assertThat(rules.evaluate(Role.AGENT, "UAT", mismatch)).anySatisfy(rule -> {
            assertThat(rule.id()).isEqualTo("DEMO-01");
            assertThat(rule.result()).isEqualTo(Outcome.INCONSISTENT);
        });
    }

    private org.springframework.test.web.servlet.ResultActions submit(TicketEvent event) throws Exception {
        return mvc.perform(post("/api/v1/webhooks/servicenow").header("X-WSO-Webhook-Secret", "local-webhook")
            .contentType("application/json").content(json.writeValueAsBytes(event)));
    }

    private static TicketEvent event(String id, String number, String actor, String title, long version) {
        return new TicketEvent(id, number, title, title, actor, "wso-support", "UAT",
            Instant.EPOCH, Instant.now(), version);
    }

    private void awaitStatus(String id, Status status) {
        await().atMost(Duration.ofSeconds(12)).untilAsserted(() -> assertThat(store.find(id).status).isEqualTo(status));
    }
}
