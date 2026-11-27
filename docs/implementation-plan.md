# Implementation plan

1. Build the Spring Boot API, Angular shell, local durable storage and queue.
2. Implement event validation, versioned processing, deterministic rules and configurable mock evidence.
3. Add Vertex AI, ServiceNow, Datastore and Pub/Sub behind explicit live configuration.
4. Add operational views, audit, access controls, filtered exports and mock approval handling.
5. Run unit, integration and browser tests. Prepare deployment artifacts without applying them.

The repository was empty at discovery. ServiceNow source versions are assumed to be monotonic nonnegative integers (`sys_mod_count` in the default REST mapping). Live investigation requires the approved identity field, environment mapping, roster schema and policy definitions. Enterprise OIDC issuer, application audience and role claims must be supplied by the client. Phase 2 uses a synthetic adapter in local mode.
