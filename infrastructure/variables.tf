variable "aws_region" {
  description = "Primary AWS region for API/Lambda/DynamoDB resources"
  type        = string
  default     = "us-east-1"
}

variable "environment" {
  description = "Deployment environment (staging or prod) — used in resource names/tags"
  type        = string
  default     = "staging"
}

variable "domain_name" {
  description = "Root domain you own for the resume site, e.g. anoopsingh.dev"
  type        = string
}

variable "subdomain" {
  description = "Subdomain to serve the site from, e.g. resume -> resume.anoopsingh.dev"
  type        = string
  default     = "resume"
}

variable "hosted_zone_id" {
  description = "Route 53 hosted zone ID for domain_name (Zxxxxxxxxxxxxx)"
  type        = string
}

variable "alert_email" {
  description = "Email address for billing + CloudWatch alarm notifications"
  type        = string
}

variable "monthly_budget_usd" {
  description = "Monthly AWS budget threshold in USD that triggers alerts"
  type        = number
  default     = 10
}
