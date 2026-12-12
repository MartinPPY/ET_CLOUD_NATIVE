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
