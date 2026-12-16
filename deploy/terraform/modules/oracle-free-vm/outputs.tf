output "public_ip" {
  description = "Point your DNS name (var.domain) at this address."
  value       = oci_core_instance.this.public_ip
}

output "ssh" {
  description = "SSH command for the owner."
  value       = "ssh ubuntu@${oci_core_instance.this.public_ip}"
}

output "url" {
  description = "Where JobRadar answers once DNS points at the VM and Caddy has its certificate."
  value       = "https://${var.domain}"
}
