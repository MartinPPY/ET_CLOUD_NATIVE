output "instances" {
  description = "Created instances, keyed by name"
  value = {
    for name, host in aws_instance.host : name => {
      associate_public_ip_address = host.associate_public_ip_address
      id                          = host.id
      private_ip                  = host.private_ip
      public_ip                   = host.public_ip
      security_group_ids          = host.vpc_security_group_ids
      subnet_id                   = host.subnet_id
      user_data                   = host.user_data
    }
  }
}
