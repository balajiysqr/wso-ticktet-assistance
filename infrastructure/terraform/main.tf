terraform {
  required_version = ">= 1.6"
  required_providers {
    google = {
      source  = "hashicorp/google"
      version = "~> 6.50"
    }
  }
}

provider "google" {
  project = var.project
  region  = var.region
}

data "google_project" "project" {
  project_id = var.project
}

locals {
  name         = "wso-intelligence-${var.environment}"
  topic        = "${local.name}-tickets"
  subscription = "${local.name}-worker"
  dead_topic   = "${local.name}-dead"
  dead_sub     = "${local.name}-dead-worker"
  pubsub_agent = "service-${data.google_project.project.number}@gcp-sa-pubsub.iam.gserviceaccount.com"
  secrets      = toset(["webhook-secret", "servicenow-token"])
  environment = merge(var.application_environment, {
    SPRING_PROFILES_ACTIVE  = var.environment
    WSO_PROJECT             = var.project
    WSO_DATASTORE_PROJECT   = var.roster_project
    WSO_AUTOMATION_DATABASE = var.automation_database
    WSO_TOPIC               = local.topic
    WSO_SUBSCRIPTION        = local.subscription
    WSO_DEAD_SUBSCRIPTION   = local.dead_sub
    WSO_PUSH_EMAIL          = google_service_account.push.email
    WSO_PUSH_AUDIENCE       = var.push_audience
    WSO_PROCESSING_TIMEOUT  = "${var.processing_timeout_seconds}s"
    WSO_APPROVALS_ENABLED   = "false"
    WSO_RETENTION_DAYS      = tostring(var.retention_days)
  })
}

resource "google_project_service" "apis" {
  for_each = toset(["run.googleapis.com", "pubsub.googleapis.com", "firestore.googleapis.com",
    "aiplatform.googleapis.com", "secretmanager.googleapis.com", "logging.googleapis.com",
  "monitoring.googleapis.com", "artifactregistry.googleapis.com", "iamcredentials.googleapis.com"])
  service            = each.value
  disable_on_destroy = false
}

resource "google_service_account" "runtime" {
  account_id   = "${var.environment}-wso-runtime"
  display_name = "WSO investigation runtime"
}

resource "google_service_account" "push" {
  account_id   = "${var.environment}-wso-push"
  display_name = "WSO Pub/Sub push signing identity"
}

resource "google_project_iam_member" "reader" {
  project = var.roster_project
  role    = "roles/datastore.viewer"
  member  = "serviceAccount:${google_service_account.runtime.email}"
}

resource "google_project_iam_member" "runtime" {
  project  = var.project
  for_each = toset(["roles/datastore.user", "roles/aiplatform.user"])
  role     = each.value
  member   = "serviceAccount:${google_service_account.runtime.email}"
}

resource "google_service_account_iam_member" "token_creator" {
  service_account_id = google_service_account.push.name
  role               = "roles/iam.serviceAccountTokenCreator"
  member             = "serviceAccount:${local.pubsub_agent}"
  depends_on         = [google_project_service.apis]
}

resource "google_firestore_database" "automation" {
  name                    = var.automation_database
  location_id             = var.firestore_location
  type                    = "FIRESTORE_NATIVE"
  delete_protection_state = "DELETE_PROTECTION_ENABLED"
  deletion_policy         = "ABANDON"
  depends_on              = [google_project_service.apis]

  lifecycle {
    precondition {
      condition     = var.roster_project != var.project
      error_message = "Use a separate automation project to keep roster access read-only."
    }
  }
}

resource "google_firestore_field" "retention" {
  for_each   = toset(["tickets", "ticketEvents", "auditLogs"])
  database   = google_firestore_database.automation.name
  collection = each.value
  field      = "expiresAt"
  ttl_config {}
  index_config {}
}

resource "google_firestore_field" "unindexed_body" {
  for_each   = toset(["tickets", "ticketEvents", "auditLogs"])
  database   = google_firestore_database.automation.name
  collection = each.value
  field      = "body"
  index_config {}
}

data "google_secret_manager_secret" "integration" {
  for_each  = local.secrets
  secret_id = "${local.name}-${each.key}"
}

resource "google_secret_manager_secret_iam_member" "runtime" {
  for_each  = data.google_secret_manager_secret.integration
  secret_id = each.value.id
  role      = "roles/secretmanager.secretAccessor"
  member    = "serviceAccount:${google_service_account.runtime.email}"
}

resource "google_pubsub_topic" "tickets" {
  name       = local.topic
  depends_on = [google_project_service.apis]
}

resource "google_pubsub_topic" "dead" {
  name                       = local.dead_topic
  message_retention_duration = "1209600s"
  depends_on                 = [google_project_service.apis]
}

resource "google_pubsub_topic_iam_member" "publish" {
  topic  = google_pubsub_topic.tickets.name
  role   = "roles/pubsub.publisher"
  member = "serviceAccount:${google_service_account.runtime.email}"
}

resource "google_pubsub_topic_iam_member" "dead_publish" {
  topic  = google_pubsub_topic.dead.name
  role   = "roles/pubsub.publisher"
  member = "serviceAccount:${local.pubsub_agent}"
}

resource "google_cloud_run_v2_service" "app" {
  name                 = local.name
  location             = var.region
  deletion_protection  = true
  ingress              = "INGRESS_TRAFFIC_ALL"
  invoker_iam_disabled = true # Spring authenticates enterprise, webhook and push traffic.

  template {
    service_account                  = google_service_account.runtime.email
    timeout                          = "${var.processing_timeout_seconds + 55}s"
    max_instance_request_concurrency = var.request_concurrency

    scaling {
      min_instance_count = 0
      max_instance_count = var.maximum_instances
    }

    containers {
      image = var.image
      resources {
        limits = { cpu = "2", memory = "1Gi" }
      }
      dynamic "env" {
        for_each = local.environment
        content {
          name  = env.key
          value = env.value
        }
      }
      dynamic "env" {
        for_each = data.google_secret_manager_secret.integration
        content {
          name = "WSO_${replace(upper(env.key), "-", "_")}"
          value_source {
            secret_key_ref {
              secret  = env.value.secret_id
              version = "latest"
            }
          }
        }
      }
    }
  }

  depends_on = [
    google_project_service.apis, google_secret_manager_secret_iam_member.runtime, google_project_iam_member.runtime,
    google_project_iam_member.reader, google_pubsub_topic_iam_member.publish, google_firestore_database.automation
  ]
}

resource "google_pubsub_subscription" "tickets" {
  name                       = local.subscription
  topic                      = google_pubsub_topic.tickets.id
  ack_deadline_seconds       = var.processing_timeout_seconds + 50
  message_retention_duration = "604800s"
  expiration_policy {
    ttl = ""
  }
  push_config {
    push_endpoint = "${google_cloud_run_v2_service.app.uri}/internal/pubsub/tickets"
    oidc_token {
      service_account_email = google_service_account.push.email
      audience              = var.push_audience
    }
  }
  retry_policy {
    minimum_backoff = "10s"
    maximum_backoff = "120s"
  }
  dead_letter_policy {
    dead_letter_topic     = google_pubsub_topic.dead.id
    max_delivery_attempts = var.delivery_attempts
  }
  depends_on = [google_pubsub_topic_iam_member.dead_publish, google_service_account_iam_member.token_creator]
}

resource "google_pubsub_subscription_iam_member" "dead_forward" {
  subscription = google_pubsub_subscription.tickets.name
  role         = "roles/pubsub.subscriber"
  member       = "serviceAccount:${local.pubsub_agent}"
}

resource "google_pubsub_subscription" "dead" {
  name                       = local.dead_sub
  topic                      = google_pubsub_topic.dead.id
  ack_deadline_seconds       = 60
  message_retention_duration = "1209600s"
  expiration_policy {
    ttl = ""
  }
  push_config {
    push_endpoint = "${google_cloud_run_v2_service.app.uri}/internal/pubsub/dead-letter"
    oidc_token {
      service_account_email = google_service_account.push.email
      audience              = var.push_audience
    }
  }
  retry_policy {
    minimum_backoff = "10s"
    maximum_backoff = "120s"
  }
  depends_on = [google_service_account_iam_member.token_creator]
}

resource "google_logging_metric" "worker_failures" {
  name   = "${local.name}-worker-failures"
  filter = "resource.type=\"cloud_run_revision\" resource.labels.service_name=\"${google_cloud_run_v2_service.app.name}\" (severity>=ERROR OR textPayload:\"Processing attempt failed\")"
  metric_descriptor {
    metric_kind = "DELTA"
    value_type  = "INT64"
  }
}

resource "google_monitoring_alert_policy" "worker_failures" {
  display_name          = "WSO processing failures (${var.environment})"
  combiner              = "OR"
  notification_channels = var.notification_channels
  conditions {
    display_name = "Processing errors in the last five minutes"
    condition_threshold {
      filter          = "resource.type = \"cloud_run_revision\" AND metric.type = \"logging.googleapis.com/user/${google_logging_metric.worker_failures.name}\""
      comparison      = "COMPARISON_GT"
      threshold_value = 4
      duration        = "0s"
      aggregations {
        alignment_period     = "300s"
        per_series_aligner   = "ALIGN_SUM"
        cross_series_reducer = "REDUCE_SUM"
      }
    }
  }
}

output "service_url" {
  value = google_cloud_run_v2_service.app.uri
}
