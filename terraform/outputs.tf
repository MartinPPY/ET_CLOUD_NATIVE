output "db_address" {
  description = "Hostname of the PostgreSQL database"
  value       = module.database.address
}

output "db_port" {
  description = "Port of the PostgreSQL database"
  value       = module.database.port
}

output "ec2_instances" {
  description = "ID, private IP and public IP of every instance, keyed by name"
  value = {
    for name, host in module.compute.instances : name => {
      id         = host.id
      private_ip = host.private_ip
      public_ip  = host.public_ip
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

output "frontend_public_ip" {
  description = "Public IP address of ec2-frontend (Elastic IP when frontend_eip is configured)"
  value       = var.frontend_eip != null ? var.frontend_eip : module.compute.instances["ec2-frontend"].public_ip
}

output "frontend_url" {
  description = "Configured public URL of the frontend (allowed in API Gateway CORS)"
  value       = local.frontend_origin
}

output "kafka_bootstrap_servers" {
  description = "Private bootstrap servers of the Kafka brokers"
  value       = join(",", [for name in ["ec2-broker-1", "ec2-broker-2"] : "${module.compute.instances[name].private_ip}:${var.kafka_broker_port}"])
}

output "kafka_private_ips" {
  description = "Private IPs of the Kafka hosts (ZooKeeper and both brokers)"
  value = {
    for name in ["ec2-zookeeper", "ec2-broker-1", "ec2-broker-2"] : name => module.compute.instances[name].private_ip
  }
}

output "kafka_ui_url" {
  description = "Configured public URL of Kafka UI on ec2-zookeeper (falls back to EIP or public IP)"
  value       = local.zookeeper_origin
}

output "db_username" {
  description = "Master username of the database (the password is never output)"
  value       = var.db_username
}

output "grafana_url" {
  description = "Configured public URL of Grafana on ec2-monitoring (falls back to EIP or public IP)"
  value       = local.monitoring_origin
}

output "monitoring_private_ip" {
  description = "Private IP of ec2-monitoring (Prometheus remote write and Loki endpoint of the agents)"
  value       = module.compute.instances["ec2-monitoring"].private_ip
}

output "monitoring_public_ip" {
  description = "Public IP address of ec2-monitoring (Elastic IP when monitoring_eip is configured)"
  value       = var.monitoring_eip != null ? var.monitoring_eip : module.compute.instances["ec2-monitoring"].public_ip
}

output "monitoring_url" {
  description = "Configured public URL of ec2-monitoring (falls back to EIP or public IP)"
  value       = local.monitoring_origin
}

output "zookeeper_public_ip" {
  description = "Public IP address of ec2-zookeeper (Elastic IP when zookeeper_eip is configured)"
  value       = var.zookeeper_eip != null ? var.zookeeper_eip : module.compute.instances["ec2-zookeeper"].public_ip
}
