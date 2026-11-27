# API documentation

The operations API is served under `/api/v1`. Local requests use HTTP Basic with demo accounts. Live requests use an enterprise bearer access token. Swagger UI is at `/swagger-ui.html` and the OpenAPI document is at `/v3/api-docs` for an authenticated administrator.

| Method | Endpoint | Purpose |
| --- | --- | --- |
| POST | `/api/v1/webhooks/servicenow` | Validate an approved ticket event and accept it durably. Supply `X-WSO-Webhook-Secret`. |
| POST | `/internal/pubsub/tickets` | Consume a signed Google push message from the configured subscription. |
| POST | `/internal/pubsub/dead-letter` | Record a failed delivery using the configured dead-letter subscription. |
| GET | `/api/v1/auth/config` | Public mode and OIDC client bootstrap settings. |
| GET | `/api/v1/auth/me` | Authenticated account, roles and runtime mode. |
| GET | `/api/v1/configuration` | Read operational mode, target and approval availability. |
| PUT | `/api/v1/configuration` | An admin can set the persisted target using `processingTargetSeconds` (30–3600). |
| GET | `/api/v1/dashboard/summary` | Counts and average completed processing duration. |
| GET | `/api/v1/dashboard/activity` | Ten recently updated tickets. |
| GET | `/api/v1/tickets` | Filter and page current ticket versions. |
| GET | `/api/v1/tickets/{id}` | Ticket detail with role-dependent masking. |
| GET | `/api/v1/tickets/{id}/investigation` | Investigation or null when unavailable. |
| GET | `/api/v1/tickets/{id}/history` | Persisted transitions for the ticket. |
| POST | `/api/v1/tickets/{id}/retry` | Requeue failed processing as an operator or admin. |
| GET | `/api/v1/approvals` | Read pending and decided mock requests. Returns an empty list in Phase 1. |
| GET | `/api/v1/approvals/{id}` | Read one mock proposal. |
| POST | `/api/v1/approvals/propose/{ticketId}` | An operator or admin can open a proposal for the verified synthetic case. |
| POST | `/api/v1/approvals/{id}/approve` | An approver can approve a current, unexpired synthetic proposal. |
| POST | `/api/v1/approvals/{id}/reject` | An approver can reject a pending synthetic proposal. |
| GET | `/api/v1/audit-logs` | Read and filter retained audit entries. |
| GET | `/api/v1/reports/export` | Export the matching ticket subset to `csv` or `xlsx`. |
| GET | `/actuator/health` | Basic public application health. |

Use zero-based `page` and `size` between 1 and 100. Ticket filters include `number` (case-insensitive substring), `status`, `role`, `environment`, `category`, `from` and `to`. The date interval is inclusive at the start and exclusive at the end, using ISO 8601 instants. Sort options use `updatedAt`, `receivedAt` or `number` followed by `,asc` or `,desc`. Audit search accepts `query`, `action`, `status`, `from` and `to`. Reports use the same ticket filters.

Webhook responses are 202 on confirmed acceptance or duplicate handling, 400 for malformed content, 401 for invalid credentials, 409 when approved ServiceNow hydration detects a changed version, 422 for events outside scope, and 503 when dependency acceptance is unconfirmed. Configure the sender to retry timeouts and transient 5xx responses with the same version. Object IDs in operations endpoints are source IDs, while approval endpoints use the proposal UUID.

The frontend periodically refreshes status and detail resources. It uses the read APIs directly for live updates.
