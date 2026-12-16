# The real deployment: JobRadar on one Always Free VM (cost 0). See ../../README.md.
#
#   cp terraform.tfvars.example terraform.tfvars   # git-ignored; no secrets in it, only OCIDs
#   terraform init -backend-config=backend.hcl     # or plain `terraform init` for local state
#   terraform plan -out tfplan && terraform apply tfplan
terraform {
  required_version = ">= 1.6"

  required_providers {
    oci = {
      source  = "oracle/oci"
      version = ">= 7.0, < 10.0"
    }
  }

  # Remote state in OCI Object Storage through its S3-compatible API (Always Free includes 20 GB).
  # The values live in backend.hcl (git-ignored), see backend.hcl.example.
  backend "s3" {}
}

# Credentials come from ~/.oci/config (API signing key created in the console), never from files here.
provider "oci" {
  region              = var.region
  config_file_profile = var.oci_profile
}

module "vm" {
  source = "../../modules/oracle-free-vm"

  tenancy_ocid       = var.tenancy_ocid
  compartment_ocid   = var.compartment_ocid
  ssh_public_key     = var.ssh_public_key
  admin_cidr         = var.admin_cidr
  domain             = var.domain
  acme_email         = var.acme_email
  budget_alert_email = var.budget_alert_email
  git_ref            = var.git_ref
  image_tag          = var.image_tag
}
