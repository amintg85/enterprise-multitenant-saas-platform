terraform {
  required_version = ">= 1.10.0"
  backend "s3" {}
  required_providers {
    aws    = { source = "hashicorp/aws", version = "~> 5.0" }
    random = { source = "hashicorp/random", version = "~> 3.6" }
  }
  # For real deployments configure an encrypted, versioned S3 backend with state locking.
  # The example intentionally does not create or access remote state during validation.
}
provider "aws" {
  region = var.region
  default_tags { tags = { Project = "nimbus", Environment = var.environment, ManagedBy = "Terraform" } }
}
