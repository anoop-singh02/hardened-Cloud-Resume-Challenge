# Scope=CLOUDFRONT WAFv2 WebACLs must be created in us-east-1. The
# root module passes aws.us_east_1 in as this module's default
# provider (see the `providers = { aws = aws.us_east_1 }` block on
# the module call), so everything below just uses the plain,
# unaliased "aws" provider.

terraform {
  required_providers {
    aws = {
      source = "hashicorp/aws"
    }
  }
}

resource "aws_wafv2_web_acl" "cloudfront" {
  name        = "cloud-resume-${var.environment}"
  description = "Rate limiting + AWS managed rules in front of the resume site"
  scope       = "CLOUDFRONT"

  default_action {
    allow {}
  }

  # Blunt but effective for a low-traffic personal site: caps any
  # single IP at 500 requests per 5-minute window.
  rule {
    name     = "rate-limit"
    priority = 1

    action {
      block {}
    }

    statement {
      rate_based_statement {
        limit              = 500
        aggregate_key_type = "IP"
      }
    }

    visibility_config {
      cloudwatch_metrics_enabled = true
      metric_name                = "cloud-resume-${var.environment}-rate-limit"
      sampled_requests_enabled   = true
    }
  }

  rule {
    name     = "aws-managed-common"
    priority = 2

    override_action {
      none {}
    }

    statement {
      managed_rule_group_statement {
        name        = "AWSManagedRulesCommonRuleSet"
        vendor_name = "AWS"
      }
    }

    visibility_config {
      cloudwatch_metrics_enabled = true
      metric_name                = "cloud-resume-${var.environment}-common-rules"
      sampled_requests_enabled   = true
    }
  }

  visibility_config {
    cloudwatch_metrics_enabled = true
    metric_name                = "cloud-resume-${var.environment}"
    sampled_requests_enabled   = true
  }
}
