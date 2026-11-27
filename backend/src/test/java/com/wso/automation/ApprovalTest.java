package com.wso.automation;

import com.wso.automation.exception.ApiException;
import com.wso.automation.model.Records.*;
import com.wso.automation.model.Status;
import com.wso.automation.repository.TicketStore;
import com.wso.automation.service.approval.ApprovalService;
import com.wso.automation.service.queue.TicketDispatch;
import java.time.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import static org.assertj.core.api.Assertions.*;
import static org.awaitility.Awaitility.await;

@SpringBootTest(properties = {
    "wso.seed-demo=false", "wso.local-database=jdbc:h2:mem:approvals", "wso.approvals-enabled=true"
})
class ApprovalTest {
    @Autowired ApprovalService approvals;
    @Autowired TicketDispatch dispatch;
    @Autowired TicketStore store;

    @Test
    void rejectsAndExpiresMockRequestsAndKeepsAccessUnconfirmedAfterCorrection() {
        prepare("reject");
        var reject = approvals.create("reject", "operator");
        assertThat(approvals.decide(reject.approval().id(), false, "approver").status()).isEqualTo(Status.REJECTED);

        prepare("expired");
        var expired = approvals.create("expired", "operator");
        store.update("expired", ticket -> {
            var a = ticket.approval;
            ticket.approval = new ApprovalRequest(a.id(), Instant.EPOCH, a.proposedCorrection(),
                a.expectedVersion(), a.existingValue(), a.proposedValue(), a.approver(), a.decision());
            return TicketStore.Change.save(ticket, null);
        });
        assertThatThrownBy(() -> approvals.decide(expired.approval().id(), true, "approver"))
            .isInstanceOf(ApiException.class).hasMessage("Approval expired");
        assertThat(store.find("expired").status).isEqualTo(Status.APPROVAL_EXPIRED);

        prepare("approved");
        var approve = approvals.create("approved", "operator");
        var pending = approvals.decide(approve.approval().id(), true, "approver");
        assertThat(pending.status()).isEqualTo(Status.VERIFICATION_PENDING);
        assertThat(pending.approval().approver()).isEqualTo("approver");
    }

    private void prepare(String id) {
        dispatch.accept(new TicketEvent(id, "INC-" + id, "Agent access denied", "Agent access denied", "demo-mapping",
            "wso-support", "UAT", Instant.EPOCH, Instant.now(), 1L));
        await().atMost(Duration.ofSeconds(12)).untilAsserted(
            () -> assertThat(store.find(id).status).isEqualTo(Status.COMPLETED));
    }
}
