package com.wso.automation.service.queue;

import static com.wso.automation.repository.TicketStore.Change.*;
import com.wso.automation.config.Settings;
import com.wso.automation.integration.ai.*;
import com.wso.automation.integration.ai.Intelligence.*;
import com.wso.automation.integration.datastore.RosterRepository;
import com.wso.automation.model.Records.*;
import com.wso.automation.model.Status;
import com.wso.automation.repository.TicketStore;
import com.wso.automation.service.rules.RuleEngine;
import jakarta.annotation.PreDestroy;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;
import org.slf4j.*;
import org.springframework.stereotype.Service;

@Service
public class TicketProcessor {
    private static final Logger LOG = LoggerFactory.getLogger(TicketProcessor.class);
    private final TicketStore store;
    private final Settings settings;
    private final Intelligence ai;
    private final RosterRepository roster;
    private final RuleEngine rules;
    private final Semaphore slots;
    private final ExecutorService calls;

    public TicketProcessor(TicketStore store, Settings settings, Intelligence ai, RosterRepository roster, RuleEngine rules) {
        this.store = store;
        this.settings = settings;
        this.ai = ai;
        this.roster = roster;
        this.rules = rules;
        slots = new Semaphore(settings.concurrency());
        calls = new ThreadPoolExecutor(settings.concurrency(), settings.concurrency(), 0, TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(settings.concurrency()), Thread.ofVirtual().factory());
    }

    public boolean process(Work work) {
        if (!slots.tryAcquire()) { return false; }
        try {
            return processWithSlot(work);
        } finally {
            slots.release();
        }
    }

    private boolean processWithSlot(Work work) {
        Instant now = Instant.now();
        Claim claim = store.update(work.id(), ticket -> claim(work, ticket, now));
        if (claim == null) { return true; }
        if (claim.lease() == null) { return false; }
        try {
            run(claim, work);
            return true;
        } catch (Superseded exception) {
            return mayAcknowledge(store.find(work.id()), work);
        } catch (InvalidOutput exception) {
            try {
                finish(work, claim.lease(), Status.MANUAL_REVIEW, "AI response failed validation");
            } catch (Superseded superseded) {
                return mayAcknowledge(store.find(work.id()), work);
            }
            return true;
        } catch (RuntimeException exception) {
            LOG.warn("Processing attempt failed correlationId={} attempt={} type={}",
                work.correlationId(), claim.attempt(), exception.getClass().getSimpleName());
            return store.update(work.id(), ticket -> {
                if (!owns(ticket, work, claim.lease())) { return unchanged(mayAcknowledge(ticket, work)); }
                Instant failedAt = Instant.now();
                if (ticket.attempts >= settings.maxAttempts()) {
                    fail(ticket, failedAt, "Processing dependencies unavailable or timed out");
                    return save(ticket, settings.local());
                }
                ticket.finishAttempt(failedAt, "RETRY");
                ticket.transition(Status.RETRY_PENDING, "worker", failedAt);
                ticket.retryAfter = failedAt.plusSeconds(Math.min(120, 2L << Math.min(ticket.attempts - 1, 6)));
                ticket.lease = null;
                ticket.leaseUntil = null;
                return save(ticket, false);
            });
        }
    }

    private TicketStore.Change<Claim> claim(Work work, Ticket ticket, Instant now) {
        if (ticket == null || !ticket.work.equals(work)) { return unchanged(null); }
        if (ticket.status == Status.FAILED) { return unchanged(settings.local() ? null : Claim.BUSY); }
        if (!ticket.status.processing() && ticket.status != Status.QUEUED && ticket.status != Status.RETRY_PENDING) {
            return unchanged(null);
        }
        if ((ticket.leaseUntil != null && ticket.leaseUntil.isAfter(now))
            || (ticket.retryAfter != null && ticket.retryAfter.isAfter(now))) {
            return unchanged(Claim.BUSY);
        }
        if (ticket.attempts >= settings.maxAttempts()) {
            fail(ticket, now, "Processing attempts exhausted");
            return save(ticket, settings.local() ? null : Claim.BUSY);
        }
        if (ticket.status.processing()) {
            ticket.finishAttempt(now, "LEASE_EXPIRED");
            ticket.transition(Status.RETRY_PENDING, "worker", now);
        }
        ticket.lease = UUID.randomUUID();
        ticket.leaseUntil = now.plus(settings.processingTimeout()).plusSeconds(20);
        ticket.retryAfter = null;
        ticket.attempts++;
        ticket.analysis = null;
        ticket.investigation = null;
        ticket.recommendation = null;
        if (ticket.processingStarted == null) { ticket.processingStarted = now; }
        ticket.processingAttempts.add(new ProcessingAttempt(ticket.attempts, now, null, null));
        ticket.transition(Status.AI_ANALYZING, "worker", now);
        return save(ticket, new Claim(ticket.lease, ticket.event, ticket.attempts, now.plus(settings.processingTimeout())));
    }

    private void run(Claim claim, Work work) {
        TicketEvent event = claim.event();
        if (!settings.assignmentGroups().contains(event.assignmentGroup()) || !settings.environments().contains(event.environment())) {
            finish(work, claim.lease(), Status.EXCLUDED, "Ticket outside configured scope");
            return;
        }
        Result<AIAnalysis> classified = call(claim, settings.aiTimeout(), () -> ai.classify(event, claim.attempt()));
        AIAnalysis analysis = AiValidation.classification(classified.value(), event.environment());
        mutate(work, claim.lease(), ticket -> {
            ticket.analysis = analysis;
            ticket.aiUsage.add(classified.usage());
        });
        if (analysis.uncertain() || analysis.issueCategory() == Category.UNKNOWN) {
            finish(work, claim.lease(), Status.MANUAL_REVIEW, "Classification uncertainty");
            return;
        }
        if (!analysis.investigationRequired()) {
            finish(work, claim.lease(), Status.EXCLUDED, "Request outside investigation policy");
            return;
        }
        if (analysis.role() == Role.UNKNOWN || event.affectedUser() == null || event.affectedUser().isBlank()
            || !analysis.missingInformation().isEmpty() || !rules.covers(analysis.role(), event.environment())) {
            finish(work, claim.lease(), Status.MANUAL_REVIEW, "Missing approved investigation inputs");
            return;
        }
        transition(work, claim.lease(), Status.INVESTIGATING);
        List<InvestigationEvidence> evidence = call(claim, Duration.ofSeconds(45),
            () -> roster.lookup(event.affectedUser(), event.environment(), analysis.role()));
        List<RuleEvaluation> evaluations = rules.evaluate(analysis.role(), event.environment(), evidence);
        boolean verified = evaluations.stream().anyMatch(rule -> rule.result() == Outcome.INCONSISTENT);
        transition(work, claim.lease(), Status.GENERATING_RECOMMENDATION);
        Result<Interpretation> explanation = call(claim, settings.aiTimeout(), () -> ai.interpret(evaluations, evidence));
        Interpretation interpretation = AiValidation.interpretation(explanation.value(), evidence);
        mutate(work, claim.lease(), ticket -> {
            ticket.investigation = new Investigation(Instant.now(), rules.version(), evidence, evaluations,
                interpretation.summary(), verified);
            ticket.aiUsage.add(explanation.usage());
        });
        Result<Recommendation> proposed = call(claim, settings.aiTimeout(), () -> ai.recommend(evaluations, evidence, interpretation));
        Recommendation recommendation = AiValidation.recommendation(proposed.value(), evidence, evaluations);
        mutate(work, claim.lease(), ticket -> {
            ticket.recommendation = recommendation;
            ticket.aiUsage.add(proposed.usage());
            complete(ticket, recommendation.manualReview() ? Status.MANUAL_REVIEW : Status.COMPLETED, null, Instant.now());
        });
    }

    public boolean deadLetter(Work work) {
        return store.update(work.id(), ticket -> {
            if (ticket == null || !ticket.work.equals(work)) { return unchanged(true); }
            if (ticket.leaseUntil != null && ticket.leaseUntil.isAfter(Instant.now())) { return unchanged(false); }
            if (ticket.status.processing() || ticket.status == Status.QUEUED || ticket.status == Status.RETRY_PENDING) {
                fail(ticket, Instant.now(), "Queue delivery attempts exhausted");
                return save(ticket, true);
            }
            return unchanged(true);
        });
    }

    private <T> T call(Claim claim, Duration limit, Callable<T> operation) {
        long milliseconds = Math.min(limit.toMillis(), Duration.between(Instant.now(), claim.deadline()).toMillis());
        if (milliseconds <= 0) { throw new IllegalStateException("Processing deadline exceeded"); }
        Future<T> result = calls.submit(operation);
        try {
            return result.get(milliseconds, TimeUnit.MILLISECONDS);
        } catch (ExecutionException exception) {
            if (exception.getCause() instanceof InvalidOutput invalid) { throw invalid; }
            throw new IllegalStateException("Dependency failed", exception);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Processing interrupted", exception);
        } catch (TimeoutException exception) {
            throw new IllegalStateException("Dependency timed out", exception);
        } finally {
            result.cancel(true);
        }
    }

    private void transition(Work work, UUID lease, Status status) {
        mutate(work, lease, ticket -> ticket.transition(status, "worker", Instant.now()));
    }

    private void finish(Work work, UUID lease, Status status, String message) {
        mutate(work, lease, ticket -> complete(ticket, status, message, Instant.now()));
    }

    private void mutate(Work work, UUID lease, Consumer<Ticket> action) {
        store.update(work.id(), ticket -> {
            if (!owns(ticket, work, lease)) { throw new Superseded(); }
            action.accept(ticket);
            return save(ticket, null);
        });
    }

    private boolean mayAcknowledge(Ticket ticket, Work work) {
        if (ticket == null || !ticket.work.equals(work)) { return true; }
        if (ticket.status == Status.FAILED) { return settings.local(); }
        return !ticket.status.processing() && !Set.of(Status.RECEIVED, Status.QUEUED, Status.RETRY_PENDING).contains(ticket.status);
    }

    private static boolean owns(Ticket ticket, Work work, UUID lease) {
        return ticket != null && ticket.work.equals(work) && lease.equals(ticket.lease)
            && ticket.leaseUntil.isAfter(Instant.now());
    }

    private static void fail(Ticket ticket, Instant now, String reason) {
        complete(ticket, Status.FAILED, reason, now);
    }

    private static void complete(Ticket ticket, Status status, String message, Instant now) {
        ticket.finishAttempt(now, status.name());
        ticket.processingFinished = now;
        ticket.error = message;
        ticket.lease = null;
        ticket.leaseUntil = null;
        ticket.retryAfter = null;
        ticket.transition(status, "worker", now);
    }

    @PreDestroy
    void close() { calls.shutdownNow(); }

    private record Claim(UUID lease, TicketEvent event, int attempt, Instant deadline) {
        static final Claim BUSY = new Claim(null, null, 0, null);
    }
    private static final class Superseded extends RuntimeException {}
}
