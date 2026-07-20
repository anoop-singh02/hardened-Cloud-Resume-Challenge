module "database" {
  source = "./modules/database"

  environment = var.environment
}

module "waf" {
  source = "./modules/waf"

  providers = {
    aws = aws.us_east_1
  }

  environment = var.environment
}

module "api" {
  source = "./modules/api"

  environment = var.environment
  table_name  = module.database.table_name
  table_arn   = module.database.table_arn
}

module "frontend" {
  source = "./modules/frontend"

  providers = {
    aws.us_east_1 = aws.us_east_1
  }

  environment     = var.environment
  domain_name     = var.domain_name
  subdomain       = var.subdomain
  hosted_zone_id  = var.hosted_zone_id
  waf_web_acl_arn = module.waf.web_acl_arn
}

module "monitoring" {
  source = "./modules/monitoring"

  environment          = var.environment
  lambda_function_name = module.api.function_name
  alert_email          = var.alert_email
  monthly_budget_usd   = var.monthly_budget_usd
}
