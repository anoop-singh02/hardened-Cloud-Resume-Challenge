output "site_url" {
  description = "Public URL of the resume site"
  value       = module.frontend.site_url
}

output "api_endpoint" {
  description = "Base URL of the visitor-counter API"
  value       = module.api.api_endpoint
}

output "cloudfront_distribution_id" {
  description = "Needed by the frontend deploy workflow to invalidate cache"
  value       = module.frontend.distribution_id
}

output "site_bucket_name" {
  description = "Needed by the frontend deploy workflow for `aws s3 sync`"
  value       = module.frontend.bucket_name
}

output "lambda_function_name" {
  value = module.api.function_name
}
