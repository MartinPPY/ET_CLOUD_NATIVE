variable "bff_autoscaling_group_name" {
  description = "Auto Scaling group of the EKS node group that runs the BFF"
  type        = string
}

variable "bff_node_port" {
  description = "NodePort of the BFF Service"
  type        = number
}

variable "internal" {
  description = "Whether the ALB is internal (reached through the API Gateway VPC link)"
  type        = bool
  default     = true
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
