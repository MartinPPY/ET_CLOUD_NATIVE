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
  bff_autoscaling_group_name = "eks-api-asg"
  bff_node_port              = 30080
  name_prefix                = "et-sales"
  subnet_ids                 = ["subnet-a", "subnet-b"]
  vpc_cidr                   = "10.0.0.0/16"
  vpc_id                     = "vpc-test"
  vpc_link_security_group_id = "sg-vpc-link"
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
