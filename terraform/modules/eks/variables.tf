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
  description = "Node groups keyed by workload label, each with the index of the subnet it runs in"
  type = map(object({
    subnet_index = number
  }))

  validation {
    condition     = length(var.node_groups) == 2
    error_message = "The cluster must have exactly two node groups."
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
