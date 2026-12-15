resource "aws_security_group" "alb" {
  name        = "alb-sg"
  description = "Application Load Balancer in front of the BFF"
  vpc_id      = var.vpc_id

  tags = {
    Name = "sg-alb"
  }
}

# Internal ALB: only the API Gateway VPC link may reach it. Public ALB (fallback):
# open to the internet on HTTP.
resource "aws_vpc_security_group_ingress_rule" "alb_from_vpc_link" {
  count = var.internal ? 1 : 0

  security_group_id            = aws_security_group.alb.id
  description                  = "HTTP from the API Gateway VPC link"
  referenced_security_group_id = var.vpc_link_security_group_id
  ip_protocol                  = "tcp"
  from_port                    = 80
  to_port                      = 80
}

resource "aws_vpc_security_group_ingress_rule" "alb_from_internet" {
  count = var.internal ? 0 : 1

  security_group_id = aws_security_group.alb.id
  description       = "HTTP from the internet (public ALB fallback)"
  cidr_ipv4         = "0.0.0.0/0"
  ip_protocol       = "tcp"
  from_port         = 80
  to_port           = 80
}

resource "aws_vpc_security_group_egress_rule" "alb_to_vpc" {
  security_group_id = aws_security_group.alb.id
  description       = "Targets inside the VPC (EKS NodePort)"
  cidr_ipv4         = var.vpc_cidr
  ip_protocol       = "tcp"
  from_port         = 0
  to_port           = 65535
}

resource "aws_lb" "main" {
  name               = "${var.name_prefix}-alb"
  load_balancer_type = "application"
  internal           = var.internal
  security_groups    = [aws_security_group.alb.id]
  subnets            = var.subnet_ids

  # API Gateway HTTP APIs time out after 30 s.
  idle_timeout = 30

  tags = {
    Name = "${var.name_prefix}-alb"
  }
}

resource "aws_lb_target_group" "bff" {
  name        = "${var.name_prefix}-bff"
  target_type = "instance"
  protocol    = "HTTP"
  port        = var.bff_node_port
  vpc_id      = var.vpc_id

  deregistration_delay = 30

  health_check {
    path                = "/actuator/health"
    matcher             = "200"
    interval            = 15
    healthy_threshold   = 2
    unhealthy_threshold = 3
  }

  tags = {
    Name = "${var.name_prefix}-bff"
  }
}

# The node of the "api" group is registered through its Auto Scaling group, so a
# replaced node joins the target group without manual steps.
resource "aws_autoscaling_attachment" "bff" {
  autoscaling_group_name = var.bff_autoscaling_group_name
  lb_target_group_arn    = aws_lb_target_group.bff.arn
}

resource "aws_lb_listener" "http" {
  load_balancer_arn = aws_lb.main.arn
  protocol          = "HTTP"
  port              = 80

  default_action {
    type             = "forward"
    target_group_arn = aws_lb_target_group.bff.arn
  }
}

# The BFF exposes /actuator/prometheus without a token so that Alloy can scrape
# it inside the cluster. The ALB is the only way in from outside, so it answers
# 403 here. Target health checks do not go through listener rules.
resource "aws_lb_listener_rule" "block_actuator_metrics" {
  listener_arn = aws_lb_listener.http.arn
  priority     = 5

  action {
    type = "fixed-response"

    fixed_response {
      content_type = "text/plain"
      message_body = "Forbidden"
      status_code  = "403"
    }
  }

  condition {
    path_pattern {
      values = ["/actuator/prometheus", "/actuator/prometheus/*", "/actuator/metrics", "/actuator/metrics/*"]
    }
  }
}
