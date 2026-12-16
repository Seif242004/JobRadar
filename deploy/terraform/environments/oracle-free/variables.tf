variable "region" {
  description = "Home region of the tenancy (Always Free A1 capacity exists only there)."
  type        = string
  default     = "eu-frankfurt-1"
}

variable "oci_profile" {
  description = "Profile in ~/.oci/config."
  type        = string
  default     = "DEFAULT"
}

variable "tenancy_ocid" {
  type = string
}

variable "compartment_ocid" {
  type = string
}

variable "ssh_public_key" {
  type = string
}

variable "admin_cidr" {
  description = "Your public IP as x.x.x.x/32."
  type        = string
}

variable "domain" {
  type = string
}

variable "acme_email" {
  type = string
}

variable "budget_alert_email" {
  type = string
}

variable "git_ref" {
  type    = string
  default = "v2"
}

variable "image_tag" {
  type    = string
  default = "latest"
}
