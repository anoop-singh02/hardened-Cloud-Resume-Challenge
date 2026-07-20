# Remote state lives in the bucket + lock table created by
# infrastructure/bootstrap/ (see that folder's README). Fill in the
# two REPLACE-ME values below before running `terraform init` here —
# Terraform can't create the backend it's about to store state in,
# so bootstrap has to run first, by hand, with local state.
terraform {
  backend "s3" {
    bucket         = "REPLACE-ME-tfstate-bucket"
    key            = "cloud-resume/terraform.tfstate"
    region         = "us-east-1"
    dynamodb_table = "REPLACE-ME-tfstate-bucket-lock"
    encrypt        = true
  }
}
