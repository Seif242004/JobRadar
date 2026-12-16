# One Always Free Ampere A1 VM running the JobRadar compose stack behind Caddy
# (docs/v2/10-deployment.md#free-tier-hosting-one-always-free-vm).
#
#   Internet --443/80--> VM (Caddy) --> web, gateway --> services, Postgres, Kafka, Redis, S3
#
# Only 80/443 (everyone) and 22 (admin_cidr) are open in the security list. cloud-init installs
# Docker, clones the repository, generates .env with fresh local secrets ON THE VM, and starts
# `docker compose --profile edge`. No secret passes through Terraform or its state.

data "oci_identity_availability_domains" "this" {
  compartment_id = var.tenancy_ocid
}

# Latest Canonical Ubuntu 24.04 build for Arm (A1).
data "oci_core_images" "ubuntu" {
  compartment_id           = var.compartment_ocid
  operating_system         = "Canonical Ubuntu"
  operating_system_version = "24.04"
  shape                    = "VM.Standard.A1.Flex"
  sort_by                  = "TIMECREATED"
  sort_order               = "DESC"
}

locals {
  availability_domain = data.oci_identity_availability_domains.this.availability_domains[0].name
  subnet_cidr         = cidrsubnet(var.vcn_cidr, 8, 1)
}

# --- Network ------------------------------------------------------------------------------------

resource "oci_core_vcn" "this" {
  compartment_id = var.compartment_ocid
  cidr_blocks    = [var.vcn_cidr]
  display_name   = "${var.name}-vcn"
  dns_label      = "jobradar"
}

resource "oci_core_internet_gateway" "this" {
  compartment_id = var.compartment_ocid
  vcn_id         = oci_core_vcn.this.id
  display_name   = "${var.name}-igw"
  enabled        = true
}

resource "oci_core_route_table" "public" {
  compartment_id = var.compartment_ocid
  vcn_id         = oci_core_vcn.this.id
  display_name   = "${var.name}-public"

  route_rules {
    destination       = "0.0.0.0/0"
    destination_type  = "CIDR_BLOCK"
    network_entity_id = oci_core_internet_gateway.this.id
  }
}

resource "oci_core_security_list" "public" {
  compartment_id = var.compartment_ocid
  vcn_id         = oci_core_vcn.this.id
  display_name   = "${var.name}-public"

  egress_security_rules {
    destination = "0.0.0.0/0"
    protocol    = "all"
  }

  # SSH from the owner's address only.
  ingress_security_rules {
    source   = var.admin_cidr
    protocol = "6"
    tcp_options {
      min = 22
      max = 22
    }
  }

  # HTTP (ACME challenge and redirect) and HTTPS for everyone: Caddy is the only listener.
  dynamic "ingress_security_rules" {
    for_each = [80, 443]
    content {
      source   = "0.0.0.0/0"
      protocol = "6"
      tcp_options {
        min = ingress_security_rules.value
        max = ingress_security_rules.value
      }
    }
  }

  # Path MTU discovery.
  ingress_security_rules {
    source   = "0.0.0.0/0"
    protocol = "1"
    icmp_options {
      type = 3
      code = 4
    }
  }
}

resource "oci_core_subnet" "public" {
  compartment_id    = var.compartment_ocid
  vcn_id            = oci_core_vcn.this.id
  cidr_block        = local.subnet_cidr
  display_name      = "${var.name}-public"
  dns_label         = "public"
  route_table_id    = oci_core_route_table.public.id
  security_list_ids = [oci_core_security_list.public.id]
}

# --- The VM -------------------------------------------------------------------------------------

resource "oci_core_instance" "this" {
  compartment_id      = var.compartment_ocid
  availability_domain = local.availability_domain
  display_name        = "${var.name}-vm"
  shape               = "VM.Standard.A1.Flex"

  shape_config {
    ocpus         = var.ocpus
    memory_in_gbs = var.memory_gb
  }

  source_details {
    source_type             = "image"
    source_id               = data.oci_core_images.ubuntu.images[0].id
    boot_volume_size_in_gbs = var.boot_volume_gb
  }

  create_vnic_details {
    subnet_id        = oci_core_subnet.public.id
    assign_public_ip = true
    hostname_label   = var.name
  }

  metadata = {
    ssh_authorized_keys = var.ssh_public_key
    user_data = base64encode(templatefile("${path.module}/cloud-init.yaml.tftpl", {
      repo_url   = var.repo_url
      git_ref    = var.git_ref
      image_tag  = var.image_tag
      domain     = var.domain
      acme_email = var.acme_email
    }))
  }

  # A new image or cloud-init must not silently replace a VM that holds the database volume.
  lifecycle {
    ignore_changes = [source_details[0].source_id, metadata["user_data"]]
  }
}

# --- Cost guard: alert on the first cent ------------------------------------------------------

resource "oci_budget_budget" "this" {
  compartment_id = var.tenancy_ocid
  amount         = var.budget_amount
  reset_period   = "MONTHLY"
  display_name   = "${var.name}-always-free-guard"
  description    = "Alerts on any spend: this deployment is meant to cost nothing."
  target_type    = "COMPARTMENT"
  targets        = [var.compartment_ocid]
}

resource "oci_budget_alert_rule" "any_spend" {
  budget_id      = oci_budget_budget.this.id
  type           = "ACTUAL"
  threshold      = 1
  threshold_type = "PERCENTAGE"
  display_name   = "any-actual-spend"
  recipients     = var.budget_alert_email
  message        = "JobRadar's Always Free compartment has started to cost money. Check the shapes and volumes."
}
