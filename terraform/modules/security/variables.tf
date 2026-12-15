variable "private_subnet_cidrs" {
  description = "CIDR blocks of the private subnets allowed to reach PostgreSQL"
  type        = list(string)
}

variable "vpc_id" {
  description = "ID of the VPC that holds the security groups"
  type        = string
}

variable "monitoring_ingress_ports" {
  description = "TCP ports of the monitoring host that the Kafka and ZooKeeper hosts push telemetry to, keyed by purpose"
  type        = map(number)
}
