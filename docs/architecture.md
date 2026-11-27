# Architecture

A modular Spring Boot application serves a same-origin Angular console. The live runtime uses one Cloud Run deployment, one automation Firestore database, one Pub/Sub ticket topic and one dead-letter topic. In local mode, H2 serves as the automation database and durable queue source.

```mermaid
flowchart LR
    SN[ServiceNow] -->|Authenticated webhook| Ingress[Webhook API]
    Ingress -->|Persist source version| Store[(Automation database)]
    Ingress -->|Wait for publish confirmation| Queue[(Pub/Sub)]
    Queue -->|Authenticated push| Worker[Ticket processor]
    Worker -->|Classification and constrained interpretation| Vertex[Vertex AI]
    Worker -->|Read-only allowlisted lookups| Roster[(WSO Datastore)]
    Roster --> Rules[Deterministic Java rules]
    Rules --> Worker
    Worker -->|Persist outcomes before acknowledgement| Store
    Queue --> Dead[Dead-letter topic]
    Dead -->|Authenticated push| Worker
    Store --> API[Operations and reporting API]
    API --> UI[Angular console]
```

## Event and processing semantics

- Webhook authentication and schema validation precede acceptance. The ticket ID and source version identify the event. Local acknowledgement follows H2 commit. Live acknowledgement follows Pub/Sub confirmation.
- Repeated submissions while a ticket is queued may publish another envelope. Only one worker can claim the current version and retry generation. Delivery of an older version becomes a no-op.
- Pub/Sub and automation storage have independent commits. A publish failure or ambiguous response returns 503. ServiceNow must retry the same source event after a timeout or 5xx so the application can confirm dispatch. The UI retry works the same way for an ambiguous retry publication.
- Consumers persist fenced per-attempt leases with an expiry. A process restart or stale in-flight worker cannot overwrite a newer attempt. The live consumer returns a retryable response for an active lease, capacity pressure, or transient failure. Pub/Sub applies exponential backoff and forwards exhausted deliveries. Local H2 recovery resubmits eligible work after a restart.
- Processing stores transitions, evidence, policy version, bounded AI outputs, stage usage, and attempt outcomes. Firestore stores individual source events and audit records alongside a bounded current ticket snapshot. Automatic evidence collection uses a configured deadline. The default processing target is five minutes and performance depends on delivery and dependency availability.
- The browser refreshes read-only API views on a configurable interval. There is no ServiceNow poller and no scheduler in Terraform.

## Investigation outcomes

Verified facts come from normalized roster observations and deterministic rule results. AI classification routes workflow and AI interpretation is bounded to those findings. Unsupported requests are excluded and missing or uncertain evidence is routed to review. Root cause remains unconfirmed when the evidence only proves a roster inconsistency.

## Storage and capacity

The current ticket query uses a retention-window scan with server-side filtering, sorting and pagination. This is sized for a modest authorization queue. Before a high-volume rollout, measure retained ticket and audit volume and introduce indexed projections and cursor pagination if scan latency or cost warrants it. The default retention window is 90 days. Firestore TTL is eventual and the API additionally filters expired records at read time. Exports are limited to 5,000 matching rows.

## Phase 2

The feature flag enables approvals only in local mode. The mock adapter revalidates the exact proposal, authoritative synthetic evidence, rule version and source version. A committed synthetic correction reaches verification pending. A real verification procedure and a separate write-scoped correction identity are prerequisites for enabling any production correction.
