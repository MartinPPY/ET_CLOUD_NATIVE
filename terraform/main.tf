module "network" {
  source = "./modules/network"

  name_prefix          = var.project_name
  private_subnet_cidrs = var.private_subnet_cidrs
  public_subnet_cidrs  = var.public_subnet_cidrs
  vpc_cidr             = var.vpc_cidr
}

module "security" {
  source = "./modules/security"

  monitoring_ingress_ports = var.monitoring_ingress_ports
  private_subnet_cidrs     = var.private_subnet_cidrs
  vpc_id                   = module.network.vpc_id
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

# ---------------------------------------------------------------------------
# EKS, container registry and public entry point
# ---------------------------------------------------------------------------

# AWS Academy does not allow creating IAM roles: the cluster and the nodes use
# the lab role.
data "aws_iam_role" "lab" {
  name = "LabRole"
}

locals {
  public_subnet_ids = values(module.network.public_subnet_ids)
}

module "ecr" {
  source = "./modules/ecr"

  name_prefix  = var.project_name
  repositories = ["administrador", "venta", "sale-validator", "sale-processor"]
}

module "eks" {
  source = "./modules/eks"

  alb_security_group_id        = module.alb.security_group_id
  bff_node_port                = var.bff_node_port
  cluster_name                 = "${var.project_name}-eks"
  instance_type                = var.eks_node_instance_type
  kafka_broker_port            = var.kafka_broker_port
  kafka_security_group_id      = module.security.kafka_security_group_id
  kubernetes_version           = var.eks_version
  monitoring_ingress_ports     = var.monitoring_ingress_ports
  monitoring_security_group_id = module.security.monitoring_security_group_id
  rds_security_group_id        = module.security.rds_security_group_id
  role_arn                     = data.aws_iam_role.lab.arn
  subnet_ids                   = local.private_subnet_ids

  # One node per workload: Administrador + Venta on "api", SaleValidator +
  # SaleProcessor on "processing". The k8s/ manifests select them by label.
  node_groups = {
    api        = { subnet_index = 0 }
    processing = { subnet_index = 1 }
  }

  # Nodes pull images through the NAT gateway.
  depends_on = [module.network]
}

module "frontend" {
  source = "./modules/frontend"

  bucket_name = var.frontend_bucket_name
  name_prefix = var.project_name
}

module "alb" {
  source = "./modules/alb"

  bff_autoscaling_group_name   = module.eks.node_group_autoscaling_groups["api"]
  bff_node_port                = var.bff_node_port
  grafana_instance_id          = module.compute.instances["ec2-monitoring"].id
  grafana_port                 = var.grafana_port
  internal                     = var.alb_internal
  kafka_security_group_id      = module.security.kafka_security_group_id
  kafka_ui_instance_id         = module.compute.instances["ec2-zookeeper"].id
  kafka_ui_port                = var.kafka_ui_port
  monitoring_security_group_id = module.security.monitoring_security_group_id
  name_prefix                  = var.project_name
  subnet_ids                   = var.alb_internal ? local.private_subnet_ids : local.public_subnet_ids
  vpc_cidr                     = var.vpc_cidr
  vpc_id                       = module.network.vpc_id
  vpc_link_security_group_id   = module.api_gateway.vpc_link_security_group_id
}

module "api_gateway" {
  source = "./modules/api_gateway"

  alb_dns_name         = module.alb.dns_name
  alb_listener_arn     = module.alb.listener_arn
  cors_allowed_origins = concat([module.frontend.url], var.extra_cors_origins)
  entra_api_client_id  = var.entra_api_client_id
  entra_tenant_id      = var.entra_tenant_id
  name_prefix          = var.project_name
  subnet_ids           = local.private_subnet_ids
  use_vpc_link         = var.alb_internal
  vpc_cidr             = var.vpc_cidr
  vpc_id               = module.network.vpc_id
}
