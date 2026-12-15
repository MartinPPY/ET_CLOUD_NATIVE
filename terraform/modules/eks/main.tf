# EKS without Auto Mode: every AWS resource (nodes, add-ons) is declared here so
# that `terraform destroy` removes the whole cluster. Auto Mode, Karpenter or the
# AWS Load Balancer Controller would create instances, load balancers and volumes
# outside the Terraform state.
resource "aws_eks_cluster" "main" {
  name     = var.cluster_name
  version  = var.kubernetes_version
  role_arn = var.role_arn

  # Add-ons are installed below as aws_eks_addon so they live in the state.
  bootstrap_self_managed_addons = false

  access_config {
    authentication_mode                         = "API"
    bootstrap_cluster_creator_admin_permissions = true
  }

  # EKS Auto Mode disabled: the three capabilities must be false together.
  compute_config {
    enabled = false
  }

  kubernetes_network_config {
    elastic_load_balancing {
      enabled = false
    }
  }

  storage_config {
    block_storage {
      enabled = false
    }
  }

  upgrade_policy {
    support_type = "STANDARD"
  }

  vpc_config {
    subnet_ids              = var.subnet_ids
    endpoint_private_access = true
    endpoint_public_access  = true
  }

  tags = {
    Name = var.cluster_name
  }
}

# The CNI and kube-proxy must exist before the nodes so that they become Ready.
resource "aws_eks_addon" "pre_nodes" {
  for_each = toset(["vpc-cni", "kube-proxy"])

  cluster_name                = aws_eks_cluster.main.name
  addon_name                  = each.key
  resolve_conflicts_on_create = "OVERWRITE"
  resolve_conflicts_on_update = "OVERWRITE"
}

resource "aws_eks_node_group" "main" {
  for_each = var.node_groups

  cluster_name    = aws_eks_cluster.main.name
  node_group_name = "${var.cluster_name}-${each.key}"
  node_role_arn   = var.role_arn
  subnet_ids      = [for index in each.value.subnet_indexes : var.subnet_ids[index]]

  ami_type       = "AL2023_x86_64_STANDARD"
  capacity_type  = "ON_DEMAND"
  instance_types = [var.instance_type]
  disk_size      = 20

  labels = {
    workload = each.key
  }

  # One node per group by default; max_size leaves room for the scale-out demo.
  scaling_config {
    desired_size = each.value.desired_size
    min_size     = each.value.min_size
    max_size     = each.value.max_size
  }

  update_config {
    max_unavailable = 1
  }

  tags = {
    Name = "${var.cluster_name}-${each.key}"
  }

  # The demo scales the group with the AWS CLI; a later apply must not undo it.
  lifecycle {
    ignore_changes = [scaling_config[0].desired_size]
  }

  depends_on = [aws_eks_addon.pre_nodes]
}

# CoreDNS needs nodes to schedule its pods.
resource "aws_eks_addon" "coredns" {
  cluster_name                = aws_eks_cluster.main.name
  addon_name                  = "coredns"
  resolve_conflicts_on_create = "OVERWRITE"
  resolve_conflicts_on_update = "OVERWRITE"

  depends_on = [aws_eks_node_group.main]
}

# Managed node groups without a launch template use the cluster security group.
resource "aws_vpc_security_group_ingress_rule" "nodes_from_alb" {
  security_group_id            = aws_eks_cluster.main.vpc_config[0].cluster_security_group_id
  description                  = "BFF NodePort from the ALB"
  referenced_security_group_id = var.alb_security_group_id
  ip_protocol                  = "tcp"
  from_port                    = var.bff_node_port
  to_port                      = var.bff_node_port
}

resource "aws_vpc_security_group_ingress_rule" "rds_from_nodes" {
  security_group_id            = var.rds_security_group_id
  description                  = "PostgreSQL from the EKS nodes"
  referenced_security_group_id = aws_eks_cluster.main.vpc_config[0].cluster_security_group_id
  ip_protocol                  = "tcp"
  from_port                    = 5432
  to_port                      = 5432
}

resource "aws_vpc_security_group_ingress_rule" "kafka_from_nodes" {
  security_group_id            = var.kafka_security_group_id
  description                  = "Kafka brokers from the EKS nodes"
  referenced_security_group_id = aws_eks_cluster.main.vpc_config[0].cluster_security_group_id
  ip_protocol                  = "tcp"
  from_port                    = var.kafka_broker_port
  to_port                      = var.kafka_broker_port
}

# Telemetry agents (Alloy) push metrics (Prometheus remote write) and logs
# (Loki) from the cluster to ec2-monitoring.
resource "aws_vpc_security_group_ingress_rule" "monitoring_from_nodes" {
  for_each = var.monitoring_ingress_ports

  security_group_id            = var.monitoring_security_group_id
  description                  = "Telemetry pushed by the EKS nodes (${each.key})"
  referenced_security_group_id = aws_eks_cluster.main.vpc_config[0].cluster_security_group_id
  ip_protocol                  = "tcp"
  from_port                    = each.value
  to_port                      = each.value
}
