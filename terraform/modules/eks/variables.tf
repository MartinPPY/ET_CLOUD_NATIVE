variable "alb_security_group_id" {
  description = "Security group of the ALB, allowed to reach the BFF NodePort"
  type        = string
}

variable "bff_node_port" {
  description = "NodePort of the BFF Service"
  type        = number
}

variable "cluster_name" {
  description = "Name of the EKS cluster"
  type        = string
}

variable "instance_type" {
  description = "Instance type of the worker nodes"
  type        = string
}

variable "kafka_broker_port" {
  description = "TCP port of the Kafka brokers"
  type        = number
}

variable "kafka_security_group_id" {
  description = "Security group of the Kafka hosts"
  type        = string
}

variable "kubernetes_version" {
  description = "Kubernetes version; null uses the latest available"
  type        = string
  default     = null
}

variable "monitoring_ingress_ports" {
  description = "TCP ports of the monitoring host that the telemetry agents of the nodes push to, keyed by purpose"
  type        = map(number)
  default     = {}
}

variable "monitoring_security_group_id" {
  description = "Security group of the monitoring host (Prometheus remote write and Loki)"
  type        = string
}

variable "node_groups" {
  description = <<-EOT
    Node groups keyed by workload label: the indexes of the subnets they run in and the size of their
    Auto Scaling group. desired_size only applies on creation; afterwards it can be changed for the
    scale-out demo (aws eks update-nodegroup-config) without Terraform reverting it.
    Changing subnet_indexes replaces the node group.
  EOT
  type = map(object({
    subnet_indexes = list(number)
    desired_size   = number
    min_size       = number
    max_size       = number
  }))

  validation {
    condition     = length(var.node_groups) == 2
    error_message = "The cluster must have exactly two node groups."
  }

  validation {
    condition = alltrue([
      for group in values(var.node_groups) :
      group.min_size >= 1 && group.min_size <= group.desired_size && group.desired_size <= group.max_size
    ])
    error_message = "Each node group needs 1 <= min_size <= desired_size <= max_size."
  }

  validation {
    condition     = alltrue([for group in values(var.node_groups) : length(group.subnet_indexes) > 0])
    error_message = "Each node group needs at least one subnet."
  }
}

variable "rds_security_group_id" {
  description = "Security group of the PostgreSQL database"
  type        = string
}

variable "role_arn" {
  description = "IAM role used by the cluster and the nodes (LabRole in AWS Academy)"
  type        = string
}

variable "subnet_ids" {
  description = "Private subnets of the cluster and the nodes"
  type        = list(string)
}
