variable "db_name" {
  description = "Name of the initial database"
  type        = string
}

variable "engine_version" {
  description = "PostgreSQL major version"
  type        = string
}

variable "instance_class" {
  description = "RDS instance class"
  type        = string
}

variable "name_prefix" {
  description = "Prefix for the database resource names"
  type        = string
}

variable "password" {
  description = "Master password"
  type        = string
  sensitive   = true
}

variable "security_group_id" {
  description = "Security group of the database"
  type        = string
}

variable "subnet_ids" {
  description = "Private subnets of the DB subnet group, in at least two availability zones"
  type        = list(string)
}

variable "username" {
  description = "Master username"
  type        = string
}
