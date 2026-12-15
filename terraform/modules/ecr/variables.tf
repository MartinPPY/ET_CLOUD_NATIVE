variable "images_to_keep" {
  description = "Number of images kept per repository"
  type        = number
  default     = 10
}

variable "name_prefix" {
  description = "Prefix (namespace) of the repository names"
  type        = string
}

variable "repositories" {
  description = "Repository names, one per service"
  type        = list(string)
}
