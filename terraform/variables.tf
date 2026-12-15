variable "aws_region" {
  description = "AWS region. AWS Academy Learner Lab only allows us-east-1 and us-west-2."
  type        = string
  default     = "us-east-1"

  validation {
    condition     = contains(["us-east-1", "us-west-2"], var.aws_region)
    error_message = "The region must be us-east-1 or us-west-2."
  }
}

variable "db_engine_version" {
  description = "PostgreSQL major version. Must match the one in backend/docker-compose.yml."
  type        = string
  default     = "16"
}

variable "db_instance_class" {
  description = "RDS instance class"
  type        = string
  default     = "db.t3.micro"
}

variable "db_name" {
  description = "Name of the initial database"
  type        = string
  default     = "sales_db"
}

variable "db_password" {
  description = "Master password of the database. Set it with TF_VAR_db_password; never commit it."
  type        = string
  sensitive   = true

  validation {
    condition     = length(var.db_password) >= 8 && !can(regex("[/\"@ ]", var.db_password))
    error_message = "The password needs at least 8 characters and cannot contain '/', '\"', '@' or spaces."
  }
}

variable "db_username" {
  description = "Master username of the database"
  type        = string
  default     = "sales_user"
}

variable "ec2_instance_type" {
  description = "Instance type of the Kafka and monitoring hosts"
  type        = string
  default     = "t3.medium"
}

variable "monitoring_ingress_ports" {
  description = "TCP ports of the monitoring host that the Kafka hosts and the EKS nodes push telemetry to, keyed by purpose"
  type        = map(number)
  default = {
    loki          = 3100
    otlp_grpc     = 4317
    otlp_http     = 4318
    prometheus_rw = 9090
  }

  validation {
    condition     = alltrue([for port in values(var.monitoring_ingress_ports) : port >= 1 && port <= 65535 && floor(port) == port])
    error_message = "Every port must be an integer between 1 and 65535."
  }
}

variable "private_subnet_cidrs" {
  description = "CIDR blocks of the private subnets, one per availability zone"
  type        = list(string)
  default     = ["10.0.10.0/24", "10.0.11.0/24"]

  validation {
    condition     = length(var.private_subnet_cidrs) == 2 && alltrue([for cidr in var.private_subnet_cidrs : can(cidrhost(cidr, 0))])
    error_message = "Provide exactly 2 valid CIDR blocks."
  }
}

variable "project_name" {
  description = "Project name, used as prefix for resource names and as the Project tag"
  type        = string
  default     = "et-sales"
}

variable "public_subnet_cidrs" {
  description = "CIDR blocks of the public subnets, one per availability zone"
  type        = list(string)
  default     = ["10.0.0.0/24", "10.0.1.0/24"]

  validation {
    condition     = length(var.public_subnet_cidrs) == 2 && alltrue([for cidr in var.public_subnet_cidrs : can(cidrhost(cidr, 0))])
    error_message = "Provide exactly 2 valid CIDR blocks."
  }
}

variable "vpc_cidr" {
  description = "CIDR block of the VPC"
  type        = string
  default     = "10.0.0.0/16"

  validation {
    condition     = can(cidrhost(var.vpc_cidr, 0))
    error_message = "The VPC CIDR block is not valid."
  }
}

variable "alb_internal" {
  description = "Whether the ALB is internal (reached only through the API Gateway VPC link). Set to false only if AWS Academy blocks the VPC link."
  type        = bool
  default     = true
}

variable "bff_node_port" {
  description = "Fixed NodePort of the BFF (Administrador) Service; must match k8s/administrador.yaml"
  type        = number
  default     = 30080

  validation {
    condition     = var.bff_node_port >= 30000 && var.bff_node_port <= 32767 && floor(var.bff_node_port) == var.bff_node_port
    error_message = "The NodePort must be an integer between 30000 and 32767."
  }
}

variable "eks_node_instance_type" {
  description = "Instance type of the two EKS worker nodes"
  type        = string
  default     = "t3.medium"
}

variable "eks_node_group_max_size" {
  description = "Maximum nodes per EKS node group (each starts with one). Leaves room for the scale-out demo; keep the AWS Academy instance limit in mind."
  type        = number
  default     = 2

  validation {
    condition     = var.eks_node_group_max_size >= 1 && var.eks_node_group_max_size <= 3
    error_message = "eks_node_group_max_size must be between 1 and 3."
  }
}

variable "eks_version" {
  description = "Kubernetes version of the EKS cluster. Null uses the latest version available when the cluster is created."
  type        = string
  default     = null
}

variable "entra_api_client_id" {
  description = "Application (client) ID of the Entra ID API app registration (BFF). Used as JWT audience."
  type        = string

  validation {
    condition     = can(regex("^[0-9a-fA-F-]{36}$", var.entra_api_client_id))
    error_message = "The client ID must be a GUID."
  }
}

variable "entra_tenant_id" {
  description = "Directory (tenant) ID of Microsoft Entra ID. Used to build the JWT issuer."
  type        = string

  validation {
    condition     = can(regex("^[0-9a-fA-F-]{36}$", var.entra_tenant_id))
    error_message = "The tenant ID must be a GUID."
  }
}

variable "frontend_eip" {
  description = "Existing Elastic IPv4 address to associate with ec2-frontend (e.g. 44.x.x.x). Leave null to skip EIP association."
  type        = string
  default     = null

  validation {
    condition     = var.frontend_eip == null || can(cidrhost("${var.frontend_eip}/32", 0))
    error_message = "frontend_eip must be a valid IPv4 address (e.g. 44.200.10.20) or null."
  }
}

variable "frontend_url" {
  description = "Public URL used to access ec2-frontend (scheme + host, without path or trailing slash, e.g. https://app.example.com). Added to API Gateway CORS."
  type        = string
  default     = null

  validation {
    condition     = var.frontend_url == null || can(regex("^https?://[^/]+$", var.frontend_url))
    error_message = "frontend_url must be a valid origin (http:// or https:// without path or trailing slash)."
  }
}

variable "monitoring_eip" {
  description = "Existing Elastic IPv4 address to associate with ec2-monitoring (e.g. 44.x.x.x). Leave null to skip EIP association."
  type        = string
  default     = null

  validation {
    condition     = var.monitoring_eip == null || can(cidrhost("${var.monitoring_eip}/32", 0))
    error_message = "monitoring_eip must be a valid IPv4 address (e.g. 44.200.10.21) or null."
  }
}

variable "monitoring_url" {
  description = "Public URL used to access ec2-monitoring / Grafana (scheme + host, without path or trailing slash, e.g. https://grafana.example.com)."
  type        = string
  default     = null

  validation {
    condition     = var.monitoring_url == null || can(regex("^https?://[^/]+$", var.monitoring_url))
    error_message = "monitoring_url must be a valid origin (http:// or https:// without path or trailing slash)."
  }
}

variable "kafka_broker_port" {
  description = "TCP port of the Kafka brokers that the EKS pods connect to"
  type        = number
  default     = 9092
}

variable "extra_cors_origins" {
  description = "Additional browser origins allowed by the API besides frontend_url (for example http://localhost:5173)"
  type        = list(string)
  default     = []
}

variable "zookeeper_eip" {
  description = "Existing Elastic IPv4 address to associate with ec2-zookeeper (e.g. 44.x.x.x). Leave null to skip EIP association."
  type        = string
  default     = null

  validation {
    condition     = var.zookeeper_eip == null || can(cidrhost("${var.zookeeper_eip}/32", 0))
    error_message = "zookeeper_eip must be a valid IPv4 address (e.g. 44.200.10.22) or null."
  }
}

variable "zookeeper_url" {
  description = "Public URL used to access ec2-zookeeper / Kafka UI (scheme + host, without path or trailing slash, e.g. https://kafka.martin-romero.cl)."
  type        = string
  default     = null

  validation {
    condition     = var.zookeeper_url == null || can(regex("^https?://[^/]+$", var.zookeeper_url))
    error_message = "zookeeper_url must be a valid origin (http:// or https:// without path or trailing slash)."
  }
}
