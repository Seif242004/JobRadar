output "alb_dns_name" {
  value = module.jobradar.alb_dns_name
}

output "rds_endpoint" {
  value = module.jobradar.rds_endpoint
}

output "kafka_bootstrap_servers" {
  value = module.jobradar.kafka_bootstrap_servers
}

output "service_secret_names" {
  value = module.jobradar.service_secret_names
}
