package com.wso.automation.integration.pubsub;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.google.cloud.pubsub.v1.Publisher;
import com.google.protobuf.ByteString;
import com.google.pubsub.v1.PubsubMessage;
import com.google.pubsub.v1.TopicName;
import com.wso.automation.config.Settings;
import com.wso.automation.model.Records.Work;
import com.wso.automation.service.queue.TicketQueue;
import jakarta.annotation.PreDestroy;
import java.io.IOException;
import java.util.concurrent.TimeUnit;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name = "wso.live", havingValue = "true")
public class PubSubQueue implements TicketQueue {
    private final Publisher publisher;
    private final ObjectMapper mapper;

    public PubSubQueue(Settings settings, ObjectMapper mapper) throws IOException {
        this.mapper = mapper;
        publisher = Publisher.newBuilder(TopicName.of(settings.project(), settings.topic())).build();
    }

    @Override
    public void publish(Work work) {
        try {
            publisher.publish(PubsubMessage.newBuilder()
                .setData(ByteString.copyFrom(mapper.writeValueAsBytes(work)))
                .putAttributes("correlationId", work.correlationId().toString()).build()).get(15, TimeUnit.SECONDS);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Queue publish interrupted", exception);
        } catch (Exception exception) {
            throw new IllegalStateException("Queue publish could not be confirmed", exception);
        }
    }

    @PreDestroy
    public void close() { publisher.shutdown(); }
}
