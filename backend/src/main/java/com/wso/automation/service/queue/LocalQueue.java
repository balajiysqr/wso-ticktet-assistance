package com.wso.automation.service.queue;

import com.wso.automation.config.Settings;
import com.wso.automation.model.Records.Work;
import com.wso.automation.model.Status;
import com.wso.automation.repository.TicketStore;
import jakarta.annotation.PreDestroy;
import java.time.*;
import java.util.Set;
import java.util.concurrent.*;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name = "wso.mode", havingValue = "local")
public class LocalQueue implements TicketQueue {
    private final TicketStore store;
    private final TicketProcessor processor;
    private final Settings settings;
    private final ExecutorService executor;
    private final Set<Work> submitted = ConcurrentHashMap.newKeySet();

    public LocalQueue(TicketStore store, TicketProcessor processor, Settings settings) {
        this.store = store;
        this.processor = processor;
        this.settings = settings;
        executor = Executors.newFixedThreadPool(settings.concurrency(), Thread.ofVirtual().factory());
    }

    @Override
    public void publish(Work work) {
        if (submitted.add(work)) {
            executor.submit(() -> {
                try {
                    processor.process(work);
                } finally {
                    submitted.remove(work);
                }
            });
        }
    }

    @Scheduled(fixedDelayString = "${wso.local-dispatch-delay-ms:1000}")
    public void recover() {
        Instant now = Instant.now();
        store.list(now.minus(Duration.ofDays(settings.retentionDays()))).stream()
            .filter(ticket -> ticket.status == Status.QUEUED || ticket.status == Status.RETRY_PENDING
                || ticket.status.processing())
            .filter(ticket -> ticket.retryAfter == null || !ticket.retryAfter.isAfter(now))
            .filter(ticket -> ticket.leaseUntil == null || !ticket.leaseUntil.isAfter(now))
            .limit(settings.concurrency() * 2L)
            .forEach(ticket -> publish(ticket.work));
    }

    @PreDestroy
    void close() { executor.shutdownNow(); }
}
