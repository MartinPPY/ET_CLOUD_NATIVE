output "db_address" {
  description = "Hostname of the PostgreSQL database"
  value       = module.database.address
}

output "db_port" {
  description = "Port of the PostgreSQL database"
  value       = module.database.port
}

output "ec2_instances" {
  description = "ID and private IP of every instance, keyed by name"
  value = {
    for name, host in module.compute.instances : name => {
      id         = host.id
      private_ip = host.private_ip
    }
  }
}

output "nat_gateway_public_ip" {
  description = "Public IP used by the private subnets to reach the internet"
  value       = module.network.nat_gateway_public_ip
}

output "private_subnet_ids" {
  description = "IDs of the private subnets, keyed by availability zone"
  value       = module.network.private_subnet_ids
}

output "public_subnet_ids" {
  description = "IDs of the public subnets, keyed by availability zone"
  value       = module.network.public_subnet_ids
}

output "vpc_id" {
  description = "ID of the VPC"
  value       = module.network.vpc_id
}

output "api_endpoint" {
  description = "Public HTTPS endpoint of the API Gateway (VITE_API_BASE_URL of the frontend)"
  value       = module.api_gateway.api_endpoint
}

output "cloudfront_distribution_id" {
  description = "ID of the CloudFront distribution of the frontend"
  value       = module.frontend.distribution_id
}

output "ecr_registry" {
  description = "ECR registry host used to log in and tag images"
  value       = split("/", module.ecr.repository_urls["administrador"])[0]
}

output "ecr_repository_urls" {
  description = "ECR repository URL of each service"
  value       = module.ecr.repository_urls
}

output "eks_cluster_name" {
  description = "Name of the EKS cluster (aws eks update-kubeconfig --name)"
  value       = module.eks.cluster_name
}

output "frontend_bucket" {
  description = "S3 bucket that stores the frontend build"
  value       = module.frontend.bucket_name
}

output "frontend_url" {
  description = "HTTPS URL of the frontend (CloudFront)"
  value       = module.frontend.url
}

output "kafka_bootstrap_servers" {
  description = "Private bootstrap servers of the Kafka brokers"
  value       = join(",", [for name in ["ec2-zookeeper", "ec2-broker-2"] : "${module.compute.instances[name].private_ip}:${var.kafka_broker_port}"])
}

output "kafka_ui_url" {
  description = "Kafka UI behind the API Gateway (Entra ID login)"
  value       = "${module.api_gateway.api_endpoint}/kafka-ui"
}

output "db_username" {
  description = "Master username of the database (the password is never output)"
  value       = var.db_username
}

output "grafana_url" {
  description = "Grafana behind the API Gateway (Entra ID login)"
  value       = "${module.api_gateway.api_endpoint}/grafana"
}

output "monitoring_private_ip" {
  description = "Private IP of ec2-monitoring (Prometheus remote write and Loki endpoint of the agents)"
  value       = module.compute.instances["ec2-monitoring"].private_ip
}
