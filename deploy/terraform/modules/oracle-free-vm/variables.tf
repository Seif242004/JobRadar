variable "tenancy_ocid" {
  description = "OCID of the tenancy (the budget is created at tenancy level)."
  type        = string
}

variable "compartment_ocid" {
  description = "Compartment for the network and the VM."
  type        = string
}

variable "name" {
  description = "Prefix for every resource name."
  type        = string
  default     = "jobradar"
}

variable "ssh_public_key" {
  description = "Public key installed for the ubuntu user. The private key never leaves your machine."
  type        = string
}

variable "admin_cidr" {
  description = "Only this CIDR may reach SSH (your public IP as x.x.x.x/32)."
  type        = string

  validation {
    condition     = can(cidrhost(var.admin_cidr, 0)) && var.admin_cidr != "0.0.0.0/0"
    error_message = "admin_cidr must be a valid CIDR and must not open SSH to the whole internet."
  }
}

# --- Always Free limits -------------------------------------------------------------------------
# Ampere A1: 2 OCPUs and 12 GB of memory per tenancy since June 15, 2026 (it was 4 and 24);
# 200 GB of block storage in total. The validations keep this module inside the free allowance, so
# a typo cannot create a paid shape.

variable "ocpus" {
  description = "Ampere A1 OCPUs (Always Free: at most 2 per tenancy)."
  type        = number
  default     = 2

  validation {
    condition     = var.ocpus >= 1 && var.ocpus <= 2
    error_message = "Always Free allows 1 or 2 Ampere A1 OCPUs."
  }
}

variable "memory_gb" {
  description = "Memory in GB (Always Free: at most 12 per tenancy)."
  type        = number
  default     = 12

  validation {
    condition     = var.memory_gb >= 10 && var.memory_gb <= 12
    error_message = "Always Free allows up to 12 GB on Ampere A1; the stack needs at least 10."
  }
}

variable "boot_volume_gb" {
  description = "Boot volume size (Always Free: 200 GB of block storage in total)."
  type        = number
  default     = 100

  validation {
    condition     = var.boot_volume_gb >= 50 && var.boot_volume_gb <= 200
    error_message = "Boot volume must be 50 to 200 GB to stay in the free storage allowance."
  }
}

variable "vcn_cidr" {
  description = "Address range of the VCN."
  type        = string
  default     = "10.20.0.0/16"
}

# --- What cloud-init deploys --------------------------------------------------------------------

variable "repo_url" {
  description = "Public Git repository cloned onto the VM."
  type        = string
  default     = "https://github.com/Seif242004/JobRadar.git"
}

variable "git_ref" {
  description = "Branch or tag to deploy."
  type        = string
  default     = "v2"
}

variable "image_tag" {
  description = "Tag of the GHCR images to run (TAG in .env): a release such as 2.1.0 or a short commit SHA."
  type        = string
  default     = "latest"
}

variable "domain" {
  description = "DNS name pointing at the VM (for example a DuckDNS subdomain); Caddy gets its certificate."
  type        = string
}

variable "acme_email" {
  description = "Contact address for Let's Encrypt expiry notices."
  type        = string
}

# --- Cost guard ---------------------------------------------------------------------------------

variable "budget_amount" {
  description = "Monthly budget in the account currency. Any spend at all triggers the alert."
  type        = number
  default     = 1
}

variable "budget_alert_email" {
  description = "Where the budget alert is sent."
  type        = string
}
