module "network" {
  source = "./modules/network"

  name_prefix          = var.project_name
  private_subnet_cidrs = var.private_subnet_cidrs
  public_subnet_cidrs  = var.public_subnet_cidrs
  vpc_cidr             = var.vpc_cidr
}

module "security" {
  source = "./modules/security"

  private_subnet_cidrs = var.private_subnet_cidrs
  vpc_id               = module.network.vpc_id
}

# Read at the root so that the module-level depends_on below does not defer them
# to apply time.
data "aws_ami" "debian" {
  most_recent = true
  owners      = ["136693071363"] # Official Debian account.

  filter {
    name   = "name"
    values = ["debian-13-amd64-*"]
  }

  filter {
    name   = "virtualization-type"
    values = ["hvm"]
  }
}

# AWS Academy does not allow creating IAM roles: reuse the lab profile.
data "aws_iam_instance_profile" "lab" {
  name = "LabInstanceProfile"
}

locals {
  # Ordered by availability zone: [a, b].
  private_subnet_ids = values(module.network.private_subnet_ids)
}

module "database" {
  source = "./modules/database"

  db_name           = var.db_name
  engine_version    = var.db_engine_version
  instance_class    = var.db_instance_class
  name_prefix       = var.project_name
  password          = var.db_password
  security_group_id = module.security.rds_security_group_id
  subnet_ids        = local.private_subnet_ids
  username          = var.db_username
}

module "compute" {
  source = "./modules/compute"

  ami_id                = data.aws_ami.debian.id
  instance_profile_name = data.aws_iam_instance_profile.lab.name
  instance_type         = var.ec2_instance_type
  user_data             = file("${path.module}/resources/user_data.sh")

  instances = {
    "ec2-zookeeper" = {
      security_group_id = module.security.kafka_security_group_id
      subnet_id         = local.private_subnet_ids[0]
    }
    "ec2-broker-2" = {
      security_group_id = module.security.kafka_security_group_id
      subnet_id         = local.private_subnet_ids[1]
    }
    "ec2-monitoring" = {
      security_group_id = module.security.monitoring_security_group_id
      subnet_id         = local.private_subnet_ids[0]
    }
  }

  # The boot script needs internet access: create the instances only once the
  # NAT gateway, its route and the egress rules exist.
  depends_on = [module.network, module.security]
}
