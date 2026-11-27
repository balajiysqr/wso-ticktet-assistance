package com.wso.automation.controller;

import com.fasterxml.jackson.databind.*;
import com.wso.automation.config.Settings;
import com.wso.automation.exception.ApiException;
import com.wso.automation.integration.servicenow.ServiceNowIntegration;
import com.wso.automation.model.Records.*;
import com.wso.automation.service.queue.*;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Validator;
import java.io.IOException;
import java.util.*;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;

@RestController
public class InboundController {
    private final Settings settings;
    private final TicketDispatch dispatch;
    private final TicketProcessor processor;
    private final ServiceNowIntegration serviceNow;
    private final ObjectMapper mapper;
    private final Validator validator;

    public InboundController(Settings settings, TicketDispatch dispatch, TicketProcessor processor,
                             ServiceNowIntegration serviceNow, ObjectMapper mapper, Validator validator) {
        this.settings = settings;
        this.dispatch = dispatch;
        this.processor = processor;
        this.serviceNow = serviceNow;
        this.mapper = mapper;
        this.validator = validator;
    }

    @PostMapping("/api/v1/webhooks/servicenow")
    public ResponseEntity<Map<String, String>> receive(
        @RequestHeader(value = "X-WSO-Webhook-Secret", required = false) String secret,
        HttpServletRequest request) throws IOException {
        serviceNow.authenticate(secret);
        TicketEvent event = decode(body(request, 48_000), TicketEvent.class);
        return ResponseEntity.accepted().body(Map.of("result", dispatch.accept(serviceNow.validate(event))));
    }

    @PostMapping("/internal/pubsub/tickets")
    public ResponseEntity<Void> process(HttpServletRequest request) throws IOException {
        return response(processor.process(work(request, settings.subscription())));
    }

    @PostMapping("/internal/pubsub/dead-letter")
    public ResponseEntity<Void> deadLetter(HttpServletRequest request) throws IOException {
        try {
            return response(processor.deadLetter(work(request, settings.deadSubscription())));
        } catch (ApiException exception) {
            if (exception.status == HttpStatus.BAD_REQUEST) {
                org.slf4j.LoggerFactory.getLogger(InboundController.class).warn("Malformed delivery quarantined on the dead-letter topic");
                return ResponseEntity.noContent().build();
            }
            throw exception;
        }
    }

    private Work work(HttpServletRequest request, String subscription) throws IOException {
        JsonNode envelope = decode(body(request, 40_000), JsonNode.class);
        if (!("projects/" + settings.project() + "/subscriptions/" + subscription)
            .equals(envelope.path("subscription").asText())) {
            throw new ApiException(HttpStatus.FORBIDDEN, "Unapproved push subscription");
        }
        try {
            byte[] raw = Base64.getDecoder().decode(envelope.path("message").path("data").asText());
            Work work = decode(raw, Work.class);
            if (!validator.validate(work).isEmpty()) {
                throw new IllegalArgumentException("Invalid queue data");
            }
            return work;
        } catch (IllegalArgumentException exception) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Invalid queue data");
        }
    }

    private static byte[] body(HttpServletRequest request, int limit) throws IOException {
        byte[] data = request.getInputStream().readNBytes(limit + 1);
        if (data.length > limit) {
            throw new ApiException(HttpStatus.PAYLOAD_TOO_LARGE, "Request exceeds allowed size");
        }
        return data;
    }

    private <T> T decode(byte[] data, Class<T> type) {
        try {
            return Objects.requireNonNull(mapper.readerFor(type)
                .with(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
                .readValue(data));
        } catch (IOException | NullPointerException exception) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Invalid request JSON");
        }
    }

    private static ResponseEntity<Void> response(boolean acknowledge) {
        return ResponseEntity.status(acknowledge ? HttpStatus.NO_CONTENT : HttpStatus.SERVICE_UNAVAILABLE).build();
    }
}
