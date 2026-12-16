variable "region" {
  type    = string
  default = "eu-central-1"
}

variable "domain" {
  type = string
}

variable "certificate_arn" {
  description = "ACM certificate for the domain (validated out of band)."
  type        = string
}

variable "image_tag" {
  type = string
}

variable "budget_alert_email" {
  type = string
}
