# Client requirements for live operation

| Decision | Required input |
| --- | --- |
| ServiceNow | Approved table, assignment group IDs, scopes, identity and environment fields, REST access and credentials rotation, webhook retries, source version contract |
| Identity | Authoritative identity value, field type and mapping from ServiceNow to each role roster; authorization scope per enterprise user or deployment |
| Datastore | Separate roster project, database ID, approved kinds, exact lookup and observation fields, namespace-to-environment mapping, required indexes |
| Policy | Versioned supervisor and agent rules, valid active flags, standard evidence requirements, expected identity uniqueness and escalation paths |
| AI | Approved Vertex region and current model, prompt review, allowed content and unresolved sensitive-data policy, retention terms |
| Enterprise SSO | Issuer, public PKCE client, callback URLs, token audience and role claim, access token scopes and role assignment |
| Operations | Retention and backups, expected volume and latency objectives, operator escalation and alert channels, UAT test cases |
| Phase 2 | Approved correction policy, expected record version checks, exact field/value permissions, approver authorization, separate runtime identity, verification procedure and rollout approval |

The repository includes sample synthetic rules and a read-only Datastore adapter with configuration for candidate kinds. Confirm the physical schema and authoritative role sources before enabling live traffic. Apply Terraform only under the client's release and access process.
