resource "aws_instance" "host" {
  for_each = var.instances

  ami                         = var.ami_id
  instance_type               = var.instance_type
  subnet_id                   = each.value.subnet_id
  vpc_security_group_ids      = each.value.security_group_ids
  iam_instance_profile        = var.instance_profile_name
  associate_public_ip_address = each.value.associate_public_ip_address
  user_data                   = var.user_data
  user_data_replace_on_change = true

  metadata_options {
    http_endpoint = "enabled"
    http_tokens   = "required"
    # Lets containers reach the instance metadata service.
    http_put_response_hop_limit = 2
  }

  root_block_device {
    volume_size = 20
    volume_type = "gp3"
    encrypted   = true
  }

  tags = {
    Name = each.key
  }

  # A newer AMI must not replace running hosts.
  lifecycle {
    ignore_changes = [ami]
  }
}
