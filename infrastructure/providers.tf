terraform {
  required_version = ">= 1.7"

  required_providers {
    aws = {
      source  = "hashicorp/aws"
      version = "~> 5.0"
    }
    archive = {
      source  = "hashicorp/archive"
      version = "~> 2.4"
    }
  }
}

provider "aws" {
  region = var.aws_region

  default_tags {
    tags = {
      Project     = "cloud-resume-hardened"
      ManagedBy   = "terraform"
      Environment = var.environment
    }
  }
}

# ACM certs for CloudFront, and WAFv2 WebACLs scoped to CLOUDFRONT,
# must be created in us-east-1 regardless of the region everything
# else deploys to. This alias exists so those specific resources can
# opt into us-east-1 without moving the whole stack there.
provider "aws" {
  alias  = "us_east_1"
  region = "us-east-1"

  default_tags {
    tags = {
      Project     = "cloud-resume-hardened"
      ManagedBy   = "terraform"
      Environment = var.environment
    }
  }
}
