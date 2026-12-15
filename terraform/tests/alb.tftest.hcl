mock_provider "aws" {
  mock_resource "aws_lb" {
    defaults = {
      arn = "arn:aws:elasticloadbalancing:us-east-1:123456789012:loadbalancer/app/et-sales-alb/0123456789abcdef"
    }
  }

  mock_resource "aws_lb_target_group" {
    defaults = {
      arn = "arn:aws:elasticloadbalancing:us-east-1:123456789012:targetgroup/et-sales/0123456789abcdef"
    }
  }

  mock_resource "aws_lb_listener" {
    defaults = {
      arn = "arn:aws:elasticloadbalancing:us-east-1:123456789012:listener/app/et-sales-alb/0123456789abcdef/0123456789abcdef"
    }
  }
}

variables {
  bff_autoscaling_group_name   = "eks-api-asg"
  bff_node_port                = 30080
  kafka_security_group_id      = "sg-kafka"
  kafka_ui_instance_id         = "i-zookeeper"
  grafana_instance_id          = "i-monitoring"
  kafka_ui_port                = 8080
  monitoring_security_group_id = "sg-monitoring"
  name_prefix                  = "et-sales"
  subnet_ids                   = ["subnet-a", "subnet-b"]
  vpc_cidr                     = "10.0.0.0/16"
  vpc_id                       = "vpc-test"
  vpc_link_security_group_id   = "sg-vpc-link"
}

run "internal_alb" {
  command = apply

  module {
    source = "./modules/alb"
  }

  assert {
    condition     = aws_lb.main.internal && aws_security_group.alb.name == "alb-sg"
    error_message = "The ALB must be internal and use alb-sg."
  }

  assert {
    condition = (
      length(aws_vpc_security_group_ingress_rule.alb_from_internet) == 0 &&
      aws_vpc_security_group_ingress_rule.alb_from_vpc_link[0].referenced_security_group_id == var.vpc_link_security_group_id
    )
    error_message = "Only the API Gateway VPC link may reach the internal ALB."
  }

  assert {
    condition     = aws_lb_target_group.bff.port == var.bff_node_port && aws_lb_listener.http.default_action[0].target_group_arn == aws_lb_target_group.bff.arn
    error_message = "The default action must forward to the BFF NodePort."
  }

  assert {
    condition = (
      toset(one(one(aws_lb_listener_rule.kafka_ui.condition).path_pattern).values) == toset(["/kafka-ui", "/kafka-ui/*"]) &&
      aws_lb_target_group_attachment.kafka_ui.target_id == var.kafka_ui_instance_id &&
      aws_lb_target_group.kafka_ui.port == var.kafka_ui_port
    )
    error_message = "/kafka-ui must be routed to Kafka UI on ec2-zookeeper."
  }

  assert {
    condition = (
      aws_vpc_security_group_ingress_rule.kafka_ui_from_alb.security_group_id == var.kafka_security_group_id &&
      aws_vpc_security_group_ingress_rule.kafka_ui_from_alb.referenced_security_group_id == aws_security_group.alb.id &&
      aws_vpc_security_group_ingress_rule.kafka_ui_from_alb.from_port == var.kafka_ui_port &&
      aws_vpc_security_group_ingress_rule.kafka_ui_from_alb.to_port == var.kafka_ui_port
    )
    error_message = "The Kafka group must accept only the Kafka UI port from the ALB."
  }

  assert {
    condition = (
      toset(one(one(aws_lb_listener_rule.grafana.condition).path_pattern).values) == toset(["/grafana", "/grafana/*"]) &&
      aws_lb_target_group_attachment.grafana.target_id == var.grafana_instance_id &&
      aws_lb_target_group.grafana.port == var.grafana_port &&
      aws_vpc_security_group_ingress_rule.grafana_from_alb.security_group_id == var.monitoring_security_group_id &&
      aws_vpc_security_group_ingress_rule.grafana_from_alb.referenced_security_group_id == aws_security_group.alb.id &&
      aws_vpc_security_group_ingress_rule.grafana_from_alb.from_port == var.grafana_port
    )
    error_message = "/grafana must be routed to Grafana on ec2-monitoring, reachable only from the ALB."
  }

  assert {
    condition = (
      contains(one(one(aws_lb_listener_rule.block_actuator_metrics.condition).path_pattern).values, "/actuator/prometheus") &&
      aws_lb_listener_rule.block_actuator_metrics.action[0].fixed_response[0].status_code == "403"
    )
    error_message = "The ALB must block the actuator metrics endpoints from outside the cluster."
  }
}

run "public_alb_fallback" {
  command = apply

  module {
    source = "./modules/alb"
  }

  variables {
    internal                   = false
    vpc_link_security_group_id = null
  }

  assert {
    condition     = !aws_lb.main.internal && length(aws_vpc_security_group_ingress_rule.alb_from_vpc_link) == 0 && length(aws_vpc_security_group_ingress_rule.alb_from_internet) == 1
    error_message = "The fallback must expose a public ALB on HTTP."
  }
}
