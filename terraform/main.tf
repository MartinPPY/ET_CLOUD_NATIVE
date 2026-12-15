module "network" {
  source = "./modules/network"

  name_prefix          = var.project_name
  private_subnet_cidrs = var.private_subnet_cidrs
  public_subnet_cidrs  = var.public_subnet_cidrs
  vpc_cidr             = var.vpc_cidr
}

module "security" {
  source = "./modules/security"

  kafka_broker_port        = var.kafka_broker_port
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
  public_subnet_ids  = values(module.network.public_subnet_ids)

  frontend_origin = (
    var.frontend_url != null ? var.frontend_url :
    var.frontend_eip != null ? "http://${var.frontend_eip}" :
    "http://localhost:5173"
  )

  monitoring_origin = (
    var.monitoring_url != null ? var.monitoring_url :
    var.monitoring_eip != null ? "http://${var.monitoring_eip}" :
    "http://${module.compute.instances["ec2-monitoring"].public_ip}"
  )

  zookeeper_origin = (
    var.zookeeper_url != null ? var.zookeeper_url :
    var.zookeeper_eip != null ? "http://${var.zookeeper_eip}" :
    "http://${module.compute.instances["ec2-zookeeper"].public_ip}"
  )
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

  # Kafka layout: ZooKeeper + Kafka UI in the public subnet (Kafka UI is published
  # through an Elastic IP and DNS); both brokers in private subnets, one per AZ.
  instances = {
    "ec2-zookeeper" = {
      associate_public_ip_address = true
      security_group_ids = [
        module.security.zookeeper_security_group_id,
        module.security.kafka_ui_security_group_id,
      ]
      subnet_id = local.public_subnet_ids[0]
    }
    "ec2-broker-1" = {
      security_group_ids = [module.security.kafka_security_group_id]
      subnet_id          = local.private_subnet_ids[0]
    }
    "ec2-broker-2" = {
      security_group_ids = [module.security.kafka_security_group_id]
      subnet_id          = local.private_subnet_ids[1]
    }
    "ec2-monitoring" = {
      associate_public_ip_address = true
      security_group_ids          = [module.security.monitoring_security_group_id]
      subnet_id                   = local.public_subnet_ids[0]
    }
    "ec2-frontend" = {
      associate_public_ip_address = true
      security_group_ids          = [module.security.frontend_security_group_id]
      subnet_id                   = local.public_subnet_ids[0]
    }
  }

  # The boot script needs internet access: create the instances only once the
  # NAT gateway, its route and the egress rules exist.
  depends_on = [module.network, module.security]
}

data "aws_eip" "frontend" {
  count = var.frontend_eip != null ? 1 : 0

  public_ip = var.frontend_eip
}

resource "aws_eip_association" "frontend" {
  count = var.frontend_eip != null ? 1 : 0

  allocation_id = data.aws_eip.frontend[0].id
  instance_id   = module.compute.instances["ec2-frontend"].id
}

data "aws_eip" "monitoring" {
  count = var.monitoring_eip != null ? 1 : 0

  public_ip = var.monitoring_eip
}

resource "aws_eip_association" "monitoring" {
  count = var.monitoring_eip != null ? 1 : 0

  allocation_id = data.aws_eip.monitoring[0].id
  instance_id   = module.compute.instances["ec2-monitoring"].id
}

data "aws_eip" "zookeeper" {
  count = var.zookeeper_eip != null ? 1 : 0

  public_ip = var.zookeeper_eip
}

resource "aws_eip_association" "zookeeper" {
  count = var.zookeeper_eip != null ? 1 : 0

  allocation_id = data.aws_eip.zookeeper[0].id
  instance_id   = module.compute.instances["ec2-zookeeper"].id
}

# ---------------------------------------------------------------------------
# EKS, container registry and public entry point
# ---------------------------------------------------------------------------

# AWS Academy does not allow creating IAM roles: the cluster and the nodes use
# the lab role.
data "aws_iam_role" "lab" {
  name = "LabRole"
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
  # Each group can grow to eks_node_group_max_size nodes for the scale-out demo
  # (new "api" nodes join the ALB target group through its ASG attachment).
  node_groups = {
    api = {
      subnet_indexes = [0]
      desired_size   = 1
      min_size       = 1
      max_size       = var.eks_node_group_max_size
    }
    processing = {
      subnet_indexes = [1]
      desired_size   = 1
      min_size       = 1
      max_size       = var.eks_node_group_max_size
    }
  }

  # Nodes pull images through the NAT gateway.
  depends_on = [module.network]
}

module "alb" {
  source = "./modules/alb"

  bff_autoscaling_group_name = module.eks.node_group_autoscaling_groups["api"]
  bff_node_port              = var.bff_node_port
  internal                   = var.alb_internal
  name_prefix                = var.project_name
  subnet_ids                 = var.alb_internal ? local.private_subnet_ids : local.public_subnet_ids
  vpc_cidr                   = var.vpc_cidr
  vpc_id                     = module.network.vpc_id
  vpc_link_security_group_id = module.api_gateway.vpc_link_security_group_id
}

module "api_gateway" {
  source = "./modules/api_gateway"

  alb_dns_name         = module.alb.dns_name
  alb_listener_arn     = module.alb.listener_arn
  cors_allowed_origins = distinct(concat([local.frontend_origin], var.extra_cors_origins))
  entra_api_client_id  = var.entra_api_client_id
  entra_tenant_id      = var.entra_tenant_id
  name_prefix          = var.project_name
  subnet_ids           = local.private_subnet_ids
  use_vpc_link         = var.alb_internal
  vpc_cidr             = var.vpc_cidr
  vpc_id               = module.network.vpc_id
}
