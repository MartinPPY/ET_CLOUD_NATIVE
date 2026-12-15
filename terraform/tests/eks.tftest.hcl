mock_provider "aws" {}

override_resource {
  target = aws_eks_node_group.main
  values = {
    resources = [{ autoscaling_groups = [{ name = "eks-node-group-asg" }], remote_access_security_group_id = "" }]
  }
}

variables {
  alb_security_group_id        = "sg-alb"
  bff_node_port                = 30080
  cluster_name                 = "et-sales-eks"
  instance_type                = "t3.medium"
  kafka_broker_port            = 9092
  kafka_security_group_id      = "sg-kafka"
  monitoring_security_group_id = "sg-monitoring"
  monitoring_ingress_ports     = { loki = 3100, prometheus_rw = 9090 }
  rds_security_group_id        = "sg-rds"
  role_arn                     = "arn:aws:iam::123456789012:role/LabRole"
  subnet_ids                   = ["subnet-a", "subnet-b"]

  node_groups = {
    api        = { subnet_indexes = [0], desired_size = 1, min_size = 1, max_size = 2 }
    processing = { subnet_indexes = [0, 1], desired_size = 1, min_size = 1, max_size = 2 }
  }
}

run "cluster" {
  command = apply

  module {
    source = "./modules/eks"
  }

  assert {
    condition = (
      aws_eks_cluster.main.compute_config[0].enabled == false &&
      aws_eks_cluster.main.kubernetes_network_config[0].elastic_load_balancing[0].enabled == false &&
      aws_eks_cluster.main.storage_config[0].block_storage[0].enabled == false &&
      aws_eks_cluster.main.bootstrap_self_managed_addons == false
    )
    error_message = "EKS Auto Mode and self-managed add-ons must be disabled so that destroy removes everything."
  }

  assert {
    condition     = toset(keys(aws_eks_node_group.main)) == toset(["api", "processing"])
    error_message = "Expected the api and processing node groups."
  }

  assert {
    condition = alltrue([
      for key, group in aws_eks_node_group.main :
      group.labels.workload == key &&
      group.scaling_config[0].desired_size == 1 &&
      group.scaling_config[0].min_size == 1 &&
      group.scaling_config[0].max_size == 2
    ])
    error_message = "Each node group must start with one node labeled with its workload and allow scaling out to two."
  }

  assert {
    condition = (
      toset(aws_eks_node_group.main["api"].subnet_ids) == toset(["subnet-a"]) &&
      toset(aws_eks_node_group.main["processing"].subnet_ids) == toset(["subnet-a", "subnet-b"])
    )
    error_message = "Each node group must use the subnets selected by subnet_indexes."
  }

  assert {
    condition     = toset(concat(keys(aws_eks_addon.pre_nodes), [aws_eks_addon.coredns.addon_name])) == toset(["vpc-cni", "kube-proxy", "coredns"])
    error_message = "The core add-ons must be managed by Terraform."
  }

  assert {
    condition = (
      aws_vpc_security_group_ingress_rule.rds_from_nodes.security_group_id == var.rds_security_group_id &&
      aws_vpc_security_group_ingress_rule.rds_from_nodes.from_port == 5432 &&
      aws_vpc_security_group_ingress_rule.kafka_from_nodes.security_group_id == var.kafka_security_group_id &&
      aws_vpc_security_group_ingress_rule.kafka_from_nodes.from_port == var.kafka_broker_port &&
      aws_vpc_security_group_ingress_rule.nodes_from_alb.referenced_security_group_id == var.alb_security_group_id &&
      aws_vpc_security_group_ingress_rule.nodes_from_alb.from_port == var.bff_node_port &&
      aws_vpc_security_group_ingress_rule.nodes_from_alb.to_port == var.bff_node_port
    )
    error_message = "The nodes must reach PostgreSQL and Kafka, and only the ALB may reach the BFF NodePort."
  }

  assert {
    condition = (
      toset(keys(aws_vpc_security_group_ingress_rule.monitoring_from_nodes)) == toset(["loki", "prometheus_rw"]) &&
      alltrue([for key, rule in aws_vpc_security_group_ingress_rule.monitoring_from_nodes :
        rule.security_group_id == var.monitoring_security_group_id && rule.from_port == var.monitoring_ingress_ports[key]
      ])
    )
    error_message = "The nodes must push telemetry to the monitoring host only on the monitoring ports."
  }
}
