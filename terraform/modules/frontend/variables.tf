variable "bucket_name" {
  description = "Name of the S3 bucket that stores the frontend build"
  type        = string
}

variable "name_prefix" {
  description = "Prefix of the resource names"
  type        = string
}
