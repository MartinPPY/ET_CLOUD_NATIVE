variable "alb_dns_name" {
  description = "DNS name of the ALB (used only without VPC link)"
  type        = string
}

variable "alb_listener_arn" {
  description = "ARN of the ALB HTTP listener (used with VPC link)"
  type        = string
}

variable "cors_allowed_origins" {
  description = "Origins allowed to call the API from a browser"
  type        = list(string)
}

variable "entra_api_client_id" {
  description = "Client ID of the Entra ID API app registration (JWT audience)"
  type        = string
}

variable "entra_tenant_id" {
  description = "Entra ID tenant (JWT issuer)"
  type        = string
}

variable "name_prefix" {
  description = "Prefix of the resource names"
  type        = string
}

variable "subnet_ids" {
  description = "Private subnets of the VPC link"
  type        = list(string)
}

variable "throttling_burst_limit" {
  description = "Burst limit of the default stage"
  type        = number
  default     = 100
}

variable "throttling_rate_limit" {
  description = "Steady-state requests per second of the default stage"
  type        = number
  default     = 50
}

variable "use_vpc_link" {
  description = "Reach the ALB through a VPC link (internal ALB) instead of the internet"
  type        = bool
  default     = true
}

variable "vpc_cidr" {
  description = "CIDR block of the VPC"
  type        = string
}

variable "vpc_id" {
  description = "VPC of the VPC link"
  type        = string
}
