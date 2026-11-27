# Setup guide

## Local webhook

Start the local backend, then send a synthetic ticket:

```sh
curl --fail-with-body http://localhost:8090/api/v1/webhooks/servicenow \
  -H 'Content-Type: application/json' \
  -H 'X-WSO-Webhook-Secret: local-webhook' \
  --data '{
    "sourceId":"local-sample",
    "number":"INC001001",
    "shortDescription":"Agent access denied",
    "description":"Agent access denied after a roster update.",
    "affectedUser":"demo-mapping",
    "assignmentGroup":"wso-support",
    "environment":"UAT",
    "createdAt":"2026-01-01T12:00:00Z",
    "updatedAt":"2026-01-01T12:05:00Z",
    "version":1
  }'
```

The local seed includes supervisor and agent failures, a verified mapping inconsistency, missing information, new access, role elevation, duplicate delivery, ambiguous classification, and two transient dependency failures that retry automatically. For a manual retry demonstration, start with `WSO_MAX_ATTEMPTS=1` on a fresh synthetic database and retry one of the failed demo tickets as an operator. Local approval testing uses the mapping scenario with `WSO_APPROVALS_ENABLED=true`. Open its ticket detail as an operator, propose a mock correction, then sign in as the approver to act on the request.

Optional Vertex AI in local mode requires Application Default Credentials, an approved synthetic payload, `WSO_PROJECT`, `WSO_VERTEX_LOCATION`, `WSO_MODEL`, and `WSO_USE_VERTEX_LOCALLY=true`. The queue and Datastore adapter remain local.

## Live setup

Use a separate Google Cloud automation project and an approved roster project. Configure a Secret Manager secret with at least 32 unpredictable characters in `wso-intelligence-ENV-webhook-secret`, and a read-only ServiceNow bearer credential in `wso-intelligence-ENV-servicenow-token`. Provision rotation for the ServiceNow credential and redeploy revisions when environment-backed secrets change.

1. Review and confirm [client requirements](client-requirements.md). Set the UAT or production profile using Terraform.
2. Provide `WSO_ASSIGNMENT_GROUPS`, `WSO_ENVIRONMENTS`, `WSO_SERVICENOW_URL`, `WSO_SERVICENOW_TABLE`, `WSO_SERVICENOW_IDENTITY_FIELD` and `WSO_SERVICENOW_ENVIRONMENT_FIELD`.
3. Provide `WSO_ISSUER`, `WSO_AUDIENCE`, `WSO_OIDC_CLIENT_ID` and `WSO_ROLES_CLAIM`. Register the application origin and `/auth/callback` with the identity provider. Configure the application client to obtain JWT access tokens for the API audience and include the approved role array claim.
4. Provide `WSO_DATASTORE_DATABASE`, `WSO_IDENTITY_FIELD`, `WSO_ACTIVE_FIELD`, and `WSO_AUTHORITATIVE_KINDS` (CSV). Set `WSO_RECORD_ENVIRONMENT_FIELD` if roster entities carry an approved environment field. Otherwise the configured namespace and kind supply environment evidence. Set the case-sensitive maps through `SPRING_APPLICATION_JSON`. The map properties under `wso` are `namespaces` (environment to namespace), `lookups` (kind to approved equality lookup fields), and `kind-environments` (kind to one environment or `*` for namespace-isolated environments).
5. Package the signed-off rules resource in the image and set `WSO_RULES_RESOURCE` (for example `classpath:rules/client-uat.json`). Use `demo:false` and version the approved rule file. A rule can restrict its evaluation to a list of `requiredKinds`. Set `WSO_LIVE_POLICY_APPROVED=true` after that review. Set prompt directory, prompt version and a currently available Gemini model approved for the region and retention requirements.
6. Build the image with `infrastructure/deployment/build-image.sh IMAGE`. Publish it to the approved Artifact Registry, pin the image digest in Terraform variables, and review the output of `infrastructure/deployment/plan.sh /absolute/path/to/uat.tfvars`. The Terraform operator needs the ability to act as the push identity and manage IAM in the two projects.
7. After authorized deployment, configure ServiceNow to send events for relevant creates and updates. Use its immutable record ID and monotonic source record version. Provide the full event payload when possible to avoid version mismatch during detail retrieval. Set the ServiceNow read principal's allowed table fields and schedule secret rotation through the client's credential management process.

Terraform configures the two push subscriptions, retry/backoff, dead-letter retention, managed runtime identity, secret access, Firestore TTL and an error-rate alert. The HTTPS edge requires application-level credentials for operational routes. Configure a notification channel and verify delivery in UAT.
