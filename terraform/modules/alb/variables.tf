variable "bff_autoscaling_group_name" {
  description = "Auto Scaling group of the EKS node group that runs the BFF"
  type        = string
}

variable "bff_node_port" {
  description = "NodePort of the BFF Service"
  type        = number
}

variable "grafana_instance_id" {
  description = "Instance that runs Grafana (ec2-monitoring)"
  type        = string
}

variable "grafana_port" {
  description = "TCP port of Grafana on its instance"
  type        = number
  default     = 3000
}

variable "internal" {
  description = "Whether the ALB is internal (reached through the API Gateway VPC link)"
  type        = bool
  default     = true
}

variable "kafka_security_group_id" {
  description = "Security group of the Kafka hosts (Kafka UI runs on ec2-zookeeper)"
  type        = string
}

variable "kafka_ui_instance_id" {
  description = "Instance that runs Kafka UI"
  type        = string
}

variable "kafka_ui_port" {
  description = "TCP port of Kafka UI on its instance"
  type        = number
}

variable "monitoring_security_group_id" {
  description = "Security group of the monitoring host, which accepts the Grafana port from the ALB"
  type        = string
}

variable "name_prefix" {
  description = "Prefix of the resource names"
  type        = string
}

variable "subnet_ids" {
  description = "Subnets of the ALB: private when internal, public otherwise"
  type        = list(string)
}

variable "vpc_cidr" {
  description = "CIDR block of the VPC, allowed as ALB egress destination"
  type        = string
}

variable "vpc_id" {
  description = "VPC of the ALB"
  type        = string
}

variable "vpc_link_security_group_id" {
  description = "Security group of the API Gateway VPC link"
  type        = string
}
