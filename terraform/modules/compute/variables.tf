variable "ami_id" {
  description = "AMI of the instances (Debian)"
  type        = string
}

variable "instance_profile_name" {
  description = "Existing IAM instance profile that lets SSM manage the instances"
  type        = string
}

variable "instance_type" {
  description = "EC2 instance type"
  type        = string
}

variable "instances" {
  description = "Instances to create, keyed by name"
  type = map(object({
    security_group_id = string
    subnet_id         = string
  }))
}

variable "user_data" {
  description = "Boot script of the instances"
  type        = string
}
