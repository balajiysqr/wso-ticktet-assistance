package com.wso.automation.integration.datastore;

import com.google.cloud.datastore.*;
import com.wso.automation.config.Settings;
import com.wso.automation.model.Records.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Repository;

@Repository
@ConditionalOnProperty(name = "wso.live", havingValue = "true")
public class GcpRosterRepository implements RosterRepository {
    private static final Set<String> SUPERVISORS = Set.of("SupervisorRosterNew", "SupervisorRosterMockModelNew");
    private static final Set<String> AGENTS = Set.of("AgentRoster", "AgentRosterMockModel");
    private final Settings settings;
    private final Datastore datastore;

    public GcpRosterRepository(Settings settings) {
        this.settings = settings;
        datastore = DatastoreOptions.newBuilder().setProjectId(settings.datastoreProject())
            .setDatabaseId(settings.datastoreDatabase()).build().getService();
        Set<String> supported = new HashSet<>(SUPERVISORS);
        supported.addAll(AGENTS);
        if (!supported.containsAll(settings.lookups().keySet())
            || !settings.identityField().matches("[A-Za-z0-9_]{1,80}")
            || !settings.activeField().matches("[A-Za-z0-9_]{1,80}")
            || (!settings.recordEnvironmentField().isBlank() && !settings.recordEnvironmentField().matches("[A-Za-z0-9_]{1,80}"))
            || settings.lookups().values().stream().anyMatch(fields ->
                fields.isEmpty() || fields.stream().anyMatch(field -> !field.matches("[A-Za-z0-9_]{1,80}")))) {
            throw new IllegalArgumentException("Invalid approved Datastore kind or field");
        }
    }

    @Override
    public List<InvestigationEvidence> lookup(String identity, String environment, Role role) {
        if (!settings.namespaces().containsKey(environment) || role == Role.UNKNOWN || identity.isBlank()) {
            throw new IllegalArgumentException("Unapproved investigation scope");
        }
        Map<Key, InvestigationEvidence> evidence = new LinkedHashMap<>();
        Set<String> kinds = role == Role.SUPERVISOR ? SUPERVISORS : AGENTS;
        for (String kind : kinds) {
            String configured = settings.kindEnvironments().get(kind);
            if (!"*".equals(configured) && !environment.equals(configured)) {
                continue;
            }
            for (String lookup : settings.lookups().get(kind)) {
                EntityQuery query = Query.newEntityQueryBuilder().setKind(kind)
                    .setNamespace(settings.namespaces().get(environment)).setLimit(11)
                    .setFilter(StructuredQuery.PropertyFilter.eq(lookup, identity)).build();
                QueryResults<Entity> results = datastore.run(query);
                int matches = 0;
                while (results.hasNext()) {
                    Entity row = results.next();
                    if (++matches > 10) {
                        throw new IllegalStateException("Roster match limit exceeded");
                    }
                    Value<?> identityValue = row.getProperties().get(settings.identityField());
                    Value<?> activeValue = row.getProperties().get(settings.activeField());
                    String recordEnvironment = observedEnvironment(row, environment);
                    evidence.putIfAbsent(row.getKey(), new InvestigationEvidence(reference(row.getKey()), kind,
                        recordEnvironment, identityValue instanceof StringValue value && identity.equals(value.get()),
                        activeValue instanceof BooleanValue value ? value.get() : null,
                        settings.authoritativeKinds().contains(kind) && identityValue instanceof StringValue));
                }
            }
        }
        return List.copyOf(evidence.values());
    }

    private String observedEnvironment(Entity row, String configuredEnvironment) {
        if (settings.recordEnvironmentField().isBlank()) { return configuredEnvironment; }
        Value<?> observation = row.getProperties().get(settings.recordEnvironmentField());
        if (!(observation instanceof StringValue value) || value.get().isBlank()) { return null; }
        return settings.environments().contains(value.get()) ? value.get() : "[outside approved environments]";
    }

    private static String reference(Key key) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(key.toUrlSafe().getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash, 0, 16);
        } catch (java.security.NoSuchAlgorithmException exception) {
            throw new IllegalStateException(exception);
        }
    }
}
