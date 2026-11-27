package com.wso.automation.config;

import jakarta.validation.constraints.*;
import java.time.Duration;
import java.util.*;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

@ConfigurationProperties("wso")
@Validated
public record Settings(
    @NotBlank String mode, @NotBlank String webhookSecret, @NotEmpty Set<String> assignmentGroups,
    @NotEmpty Set<String> environments, @NotNull Duration processingTarget, @NotNull Duration processingTimeout,
    @NotNull Duration aiTimeout, @Min(1) @Max(20) int maxAttempts, @Min(1) @Max(32) int concurrency,
    @Min(1) int retentionDays, boolean seedDemo, boolean approvalsEnabled, @NotBlank String localDatabase,
    String project, String automationDatabase, String topic, String subscription, String deadSubscription,
    String pushAudience, String pushEmail, String issuer, String audience, String rolesClaim, String oidcClientId,
    String serviceNowUrl, String serviceNowToken, String serviceNowTable, String serviceNowIdentityField,
    String serviceNowEnvironmentField, String datastoreProject, String datastoreDatabase,
    Map<String, String> namespaces, Map<String, List<String>> lookups, Map<String, String> kindEnvironments,
    String identityField, String activeField, String recordEnvironmentField, Set<String> authoritativeKinds, String vertexLocation,
    String model, String promptVersion, String promptDirectory, boolean useVertexLocally,
    String rulesResource, boolean livePolicyApproved
) {
    public boolean local() { return "local".equals(mode); }

    public Settings {
        if (processingTimeout == null || aiTimeout == null || processingTarget == null
            || aiTimeout.isNegative() || aiTimeout.isZero() || processingTarget.isZero() || processingTarget.isNegative()
            || processingTimeout.compareTo(Duration.ofSeconds(30)) < 0
            || processingTimeout.compareTo(Duration.ofSeconds(540)) > 0
            || aiTimeout.multipliedBy(3).compareTo(processingTimeout) >= 0) {
            throw new IllegalArgumentException("Invalid processing or AI time budget");
        }
        if (!"local".equals(mode)) {
            if (!Set.of("uat", "prod").contains(mode) || seedDemo || approvalsEnabled || !livePolicyApproved) {
                throw new IllegalArgumentException("Live mode requires approved policy and disables demo data and mock corrections");
            }
            for (String value : Arrays.asList(webhookSecret, project, automationDatabase, topic, subscription,
                deadSubscription, pushAudience, pushEmail, issuer, audience, rolesClaim, oidcClientId, serviceNowUrl,
                serviceNowToken, serviceNowTable, serviceNowIdentityField, serviceNowEnvironmentField,
                datastoreProject, datastoreDatabase, identityField, activeField, vertexLocation,
                model, promptVersion, promptDirectory, rulesResource)) {
                if (value == null || value.isBlank()) {
                    throw new IllegalArgumentException("Live configuration is incomplete");
                }
            }
            if (webhookSecret.length() < 32 || !issuer.startsWith("https://") || !serviceNowUrl.startsWith("https://")
                || !pushAudience.startsWith("https://") || rulesResource.equals("classpath:rules/demo.json")
                || namespaces == null || !namespaces.keySet().containsAll(environments) || lookups == null
                || lookups.isEmpty() || kindEnvironments == null || !kindEnvironments.keySet().equals(lookups.keySet())
                || kindEnvironments.values().stream().anyMatch(value -> !"*".equals(value) && !environments.contains(value))
                || authoritativeKinds == null || authoritativeKinds.isEmpty() || !lookups.keySet().containsAll(authoritativeKinds)) {
                throw new IllegalArgumentException("Live configuration requires HTTPS and an approved evidence mapping");
            }
        }
    }
}
