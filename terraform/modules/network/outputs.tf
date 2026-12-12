output "nat_gateway_public_ip" {
  description = "Public IP of the NAT gateway"
  value       = aws_eip.nat.public_ip
}

output "private_subnet_ids" {
  description = "IDs of the private subnets, keyed by availability zone"
  value       = { for az, subnet in aws_subnet.private : az => subnet.id }

  # Consumers of these subnets need the outbound route to be in place.
  depends_on = [aws_route.private_nat, aws_route_table_association.private]
}

output "public_subnet_ids" {
  description = "IDs of the public subnets, keyed by availability zone"
  value       = { for az, subnet in aws_subnet.public : az => subnet.id }

  depends_on = [aws_route.public_internet, aws_route_table_association.public]
}

output "vpc_id" {
  description = "ID of the VPC"
  value       = aws_vpc.main.id
}
