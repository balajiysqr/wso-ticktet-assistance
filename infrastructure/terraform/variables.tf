variable "project" { type = string }
variable "roster_project" { type = string }
variable "region" { type = string }
variable "firestore_location" { type = string }
variable "automation_database" { type = string }
variable "image" {
  type        = string
  description = "Published application image, preferably pinned to a digest."
}
variable "push_audience" {
  type        = string
  description = "Unique HTTPS audience identifier bound by Spring to the push service account."
}
variable "environment" {
  type = string
  validation {
    condition     = contains(["uat", "prod"], var.environment)
    error_message = "The environment must be uat or prod."
  }
}
variable "application_environment" {
  type        = map(string)
  description = "Approved, nonsecret WSO settings and Spring JSON map settings."
}
variable "processing_timeout_seconds" {
  type    = number
  default = 180
  validation {
    condition     = var.processing_timeout_seconds >= 90 && var.processing_timeout_seconds <= 540
    error_message = "Choose a processing timeout between 90 and 540 seconds."
  }
}
variable "retention_days" {
  type    = number
  default = 90
}
variable "maximum_instances" {
  type    = number
  default = 8
}
variable "request_concurrency" {
  type    = number
  default = 12
}
variable "delivery_attempts" {
  type    = number
  default = 12
  validation {
    condition     = var.delivery_attempts >= 5 && var.delivery_attempts <= 100
    error_message = "Pub/Sub supports a dead-letter threshold from 5 to 100."
  }
}
variable "notification_channels" {
  type    = list(string)
  default = []
}
