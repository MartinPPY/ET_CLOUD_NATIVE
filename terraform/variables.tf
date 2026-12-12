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
