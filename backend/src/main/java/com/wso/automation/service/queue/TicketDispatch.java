package com.wso.automation.service.queue;

import static com.wso.automation.repository.TicketStore.Change.*;
import com.wso.automation.model.Records.*;
import com.wso.automation.model.Status;
import com.wso.automation.repository.TicketStore;
import com.wso.automation.exception.ApiException;
import java.time.Instant;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

@Service
public class TicketDispatch {
    private final TicketStore store;
    private final TicketQueue queue;

    public TicketDispatch(TicketStore store, TicketQueue queue) {
        this.store = store;
        this.queue = queue;
    }

    public String accept(TicketEvent event) {
        Work work = store.update(event.sourceId(), current -> {
            if (current != null && current.work.version() >= event.version()) {
                boolean redispatch = current.work.version() == event.version() && current.status == Status.QUEUED;
                return unchanged(redispatch ? current.work : null);
            }
            Ticket ticket = Ticket.accept(event, current, Instant.now());
            return save(ticket, ticket.work);
        });
        if (work != null) { publish(work); }
        return work == null ? "ALREADY_ACCEPTED" : "QUEUED";
    }

    public void retry(String id, String actor) {
        Work work = store.update(id, ticket -> {
            if (ticket == null) { throw new ApiException(HttpStatus.NOT_FOUND, "Ticket not found"); }
            if (ticket.status == Status.RETRY_PENDING && ticket.attempts == 0) {
                return unchanged(ticket.work);
            }
            if (ticket.status != Status.FAILED) {
                throw new ApiException(HttpStatus.CONFLICT, "Only failed processing can be retried");
            }
            ticket.attempts = 0;
            ticket.error = null;
            ticket.retryAfter = null;
            ticket.processingStarted = null;
            ticket.processingFinished = null;
            ticket.analysis = null;
            ticket.investigation = null;
            ticket.recommendation = null;
            ticket.work = new Work(id, ticket.work.version(), ticket.work.generation() + 1, java.util.UUID.randomUUID());
            ticket.transition(Status.RETRY_PENDING, actor, Instant.now());
            return save(ticket, ticket.work);
        });
        publish(work);
    }

    private void publish(Work work) {
        try {
            queue.publish(work);
        } catch (IllegalStateException exception) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE,
                "Queue acceptance could not be confirmed. Retry the same request.");
        }
    }
}
