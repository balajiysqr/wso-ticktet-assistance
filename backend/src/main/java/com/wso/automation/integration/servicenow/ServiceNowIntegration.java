package com.wso.automation.integration.servicenow;

import com.fasterxml.jackson.databind.JsonNode;
import com.wso.automation.config.Settings;
import com.wso.automation.exception.ApiException;
import com.wso.automation.model.Records.TicketEvent;
import jakarta.validation.Validator;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import org.springframework.http.*;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

@Service
public class ServiceNowIntegration {
    private final Settings settings;
    private final Validator validator;
    private final RestClient client;

    public ServiceNowIntegration(Settings settings, Validator validator) {
        this.settings = settings;
        this.validator = validator;
        var http = java.net.http.HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5))
            .followRedirects(java.net.http.HttpClient.Redirect.NEVER).build();
        var factory = new JdkClientHttpRequestFactory(http);
        factory.setReadTimeout(Duration.ofSeconds(10));
        client = RestClient.builder().requestFactory(factory).build();
        if (!settings.local() && List.of(settings.serviceNowTable(), settings.serviceNowIdentityField(),
            settings.serviceNowEnvironmentField()).stream().anyMatch(value -> !value.matches("[A-Za-z0-9_]{1,80}"))) {
            throw new IllegalArgumentException("Invalid approved ServiceNow table or field");
        }
    }

    public void authenticate(String provided) {
        if (provided == null || !MessageDigest.isEqual(settings.webhookSecret().getBytes(StandardCharsets.UTF_8),
            provided.getBytes(StandardCharsets.UTF_8))) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, "Invalid webhook credential");
        }
    }

    public TicketEvent validate(TicketEvent event) {
        if (!validator.validate(event).isEmpty()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Invalid ticket event");
        }
        if (event.assignmentGroup() != null && !settings.assignmentGroups().contains(event.assignmentGroup())) {
            throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "Ticket outside configured scope");
        }
        TicketEvent complete = !settings.local()
            && (event.description() == null || event.shortDescription() == null || event.assignmentGroup() == null
                || event.environment() == null || event.createdAt() == null) ? retrieve(event) : event;
        if (!validator.validate(complete).isEmpty() || complete.shortDescription() == null || complete.description() == null
            || complete.createdAt() == null || complete.updatedAt().isBefore(complete.createdAt())) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Ticket event is incomplete or invalid");
        }
        if (complete.assignmentGroup() == null || complete.environment() == null
            || !settings.assignmentGroups().contains(complete.assignmentGroup())
            || !settings.environments().contains(complete.environment())) {
            throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "Ticket outside configured scope");
        }
        return complete;
    }

    private TicketEvent retrieve(TicketEvent event) {
        JsonNode row;
        try {
            var fields = String.join(",", "sys_id", "number", "short_description", "description",
                settings.serviceNowIdentityField(), "assignment_group", settings.serviceNowEnvironmentField(),
                "sys_created_on", "sys_updated_on", "sys_mod_count");
            JsonNode response = client.get().uri(settings.serviceNowUrl().replaceAll("/+$", "")
                + "/api/now/table/{table}/{id}?sysparm_fields={fields}&sysparm_display_value=false",
                settings.serviceNowTable(), event.sourceId(), fields)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + settings.serviceNowToken())
                .retrieve().body(JsonNode.class);
            row = Objects.requireNonNull(response).required("result");
        } catch (RuntimeException exception) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "ServiceNow detail retrieval failed");
        }
        try {
            String id = row.required("sys_id").asText();
            String number = row.required("number").asText();
            long version = Long.parseLong(row.required("sys_mod_count").asText());
            if (!event.sourceId().equals(id) || !event.number().equals(number) || event.version() != version) {
                throw new ApiException(HttpStatus.CONFLICT, "ServiceNow record version differs from the event");
            }
            return new TicketEvent(id, number, value(row, "short_description"), value(row, "description"),
                value(row, settings.serviceNowIdentityField()), value(row, "assignment_group"),
                value(row, settings.serviceNowEnvironmentField()), timestamp(row, "sys_created_on"),
                timestamp(row, "sys_updated_on"), version);
        } catch (ApiException exception) {
            throw exception;
        } catch (RuntimeException exception) {
            throw new ApiException(HttpStatus.BAD_GATEWAY, "ServiceNow returned invalid approved fields");
        }
    }

    private static String value(JsonNode row, String field) {
        JsonNode node = row.path(field);
        if (node.isObject()) { node = node.path("value"); }
        return node.isValueNode() && !node.isNull() ? node.asText() : null;
    }

    private static Instant timestamp(JsonNode row, String field) {
        return LocalDateTime.parse(row.required(field).asText(), DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"))
            .toInstant(ZoneOffset.UTC);
    }
}
