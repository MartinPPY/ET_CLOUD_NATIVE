# AWS rejects group names that start with "sg-", so the requested names
# (sg-kafka, sg-zookeeper, sg-monitoring, sg-frontend) are applied as Name tags.
# sg-kafka keeps its original description (changing it would replace the group);
# it is now attached only to the brokers in the private subnets.
resource "aws_security_group" "kafka" {
  name        = "kafka-sg"
  description = "Kafka and ZooKeeper hosts"
  vpc_id      = var.vpc_id

  tags = {
    Name = "sg-kafka"
  }
}

# ZooKeeper + Kafka UI host. It lives in a public subnet only because Kafka UI
# needs a public Elastic IP; ZooKeeper itself is reachable only from the brokers.
resource "aws_security_group" "zookeeper" {
  name        = "zookeeper-sg"
  description = "ZooKeeper and Kafka UI host (public subnet)"
  vpc_id      = var.vpc_id

  tags = {
    Name = "sg-zookeeper"
  }
}

resource "aws_security_group" "monitoring" {
  name        = "monitoring-sg"
  description = "Monitoring host"
  vpc_id      = var.vpc_id

  tags = {
    Name = "sg-monitoring"
  }
}

resource "aws_security_group" "rds" {
  name        = "rds-sg"
  description = "PostgreSQL database"
  vpc_id      = var.vpc_id

  tags = {
    Name = "sg-rds"
  }
}

resource "aws_security_group" "frontend" {
  name        = "frontend-sg"
  description = "Frontend web server (HTTP and HTTPS only)"
  vpc_id      = var.vpc_id

  tags = {
    Name = "sg-frontend"
  }
}

resource "aws_security_group" "kafka_ui" {
  name        = "kafka-ui-sg"
  description = "Public HTTP and HTTPS ingress for Kafka UI on ec2-zookeeper"
  vpc_id      = var.vpc_id

  tags = {
    Name = "sg-kafka-ui"
  }
}

resource "aws_vpc_security_group_ingress_rule" "kafka_from_kafka" {
  security_group_id            = aws_security_group.kafka.id
  description                  = "All traffic between Kafka and ZooKeeper hosts"
  referenced_security_group_id = aws_security_group.kafka.id
  ip_protocol                  = "-1"
}

resource "aws_vpc_security_group_ingress_rule" "kafka_from_monitoring" {
  security_group_id            = aws_security_group.kafka.id
  description                  = "All traffic from the monitoring host"
  referenced_security_group_id = aws_security_group.monitoring.id
  ip_protocol                  = "-1"
}

# Kafka UI and the topic initializer on ec2-zookeeper reach the brokers.
resource "aws_vpc_security_group_ingress_rule" "kafka_from_zookeeper" {
  security_group_id            = aws_security_group.kafka.id
  description                  = "Kafka protocol from the ZooKeeper / Kafka UI host"
  referenced_security_group_id = aws_security_group.zookeeper.id
  ip_protocol                  = "tcp"
  from_port                    = var.kafka_broker_port
  to_port                      = var.kafka_broker_port
}

# ZooKeeper only accepts client connections from the brokers, never from the internet.
resource "aws_vpc_security_group_ingress_rule" "zookeeper_from_kafka" {
  security_group_id            = aws_security_group.zookeeper.id
  description                  = "ZooKeeper client port from the Kafka brokers"
  referenced_security_group_id = aws_security_group.kafka.id
  ip_protocol                  = "tcp"
  from_port                    = var.zookeeper_port
  to_port                      = var.zookeeper_port
}

resource "aws_vpc_security_group_ingress_rule" "zookeeper_from_monitoring" {
  for_each = var.zookeeper_scrape_ports

  security_group_id            = aws_security_group.zookeeper.id
  description                  = "Prometheus scrape from the monitoring host (${each.key})"
  referenced_security_group_id = aws_security_group.monitoring.id
  ip_protocol                  = "tcp"
  from_port                    = each.value
  to_port                      = each.value
}

resource "aws_vpc_security_group_ingress_rule" "monitoring_from_zookeeper" {
  for_each = var.monitoring_ingress_ports

  security_group_id            = aws_security_group.monitoring.id
  description                  = "Telemetry pushed by the ZooKeeper host (${each.key})"
  referenced_security_group_id = aws_security_group.zookeeper.id
  ip_protocol                  = "tcp"
  from_port                    = each.value
  to_port                      = each.value
}

resource "aws_vpc_security_group_ingress_rule" "monitoring_from_kafka" {
  for_each = var.monitoring_ingress_ports

  security_group_id            = aws_security_group.monitoring.id
  description                  = "Telemetry pushed by Kafka and ZooKeeper hosts (${each.key})"
  referenced_security_group_id = aws_security_group.kafka.id
  ip_protocol                  = "tcp"
  from_port                    = each.value
  to_port                      = each.value
}

resource "aws_vpc_security_group_ingress_rule" "monitoring_http_from_internet" {
  security_group_id = aws_security_group.monitoring.id
  description       = "HTTP from the internet"
  cidr_ipv4         = "0.0.0.0/0"
  from_port         = 80
  to_port           = 80
  ip_protocol       = "tcp"
}

resource "aws_vpc_security_group_ingress_rule" "monitoring_https_from_internet" {
  security_group_id = aws_security_group.monitoring.id
  description       = "HTTPS from the internet"
  cidr_ipv4         = "0.0.0.0/0"
  from_port         = 443
  to_port           = 443
  ip_protocol       = "tcp"
}

resource "aws_vpc_security_group_egress_rule" "kafka" {
  security_group_id = aws_security_group.kafka.id
  description       = "Outbound traffic (packages and SSM through the NAT gateway)"
  cidr_ipv4         = "0.0.0.0/0"
  ip_protocol       = "-1"
}

resource "aws_vpc_security_group_egress_rule" "zookeeper" {
  security_group_id = aws_security_group.zookeeper.id
  description       = "Outbound traffic (packages, SSM, Certbot and the brokers)"
  cidr_ipv4         = "0.0.0.0/0"
  ip_protocol       = "-1"
}

resource "aws_vpc_security_group_egress_rule" "monitoring" {
  security_group_id = aws_security_group.monitoring.id
  description       = "Outbound traffic (packages and SSM through the NAT gateway)"
  cidr_ipv4         = "0.0.0.0/0"
  ip_protocol       = "-1"
}

# Open to the private subnets until the backend has its own security group.
resource "aws_vpc_security_group_ingress_rule" "rds_from_private_subnets" {
  for_each = toset(var.private_subnet_cidrs)

  security_group_id = aws_security_group.rds.id
  description       = "PostgreSQL from a private subnet"
  cidr_ipv4         = each.value
  from_port         = 5432
  to_port           = 5432
  ip_protocol       = "tcp"
}

resource "aws_vpc_security_group_ingress_rule" "frontend_http_from_internet" {
  security_group_id = aws_security_group.frontend.id
  description       = "HTTP from the internet"
  cidr_ipv4         = "0.0.0.0/0"
  from_port         = 80
  to_port           = 80
  ip_protocol       = "tcp"
}

resource "aws_vpc_security_group_ingress_rule" "frontend_https_from_internet" {
  security_group_id = aws_security_group.frontend.id
  description       = "HTTPS from the internet"
  cidr_ipv4         = "0.0.0.0/0"
  from_port         = 443
  to_port           = 443
  ip_protocol       = "tcp"
}

resource "aws_vpc_security_group_egress_rule" "frontend" {
  security_group_id = aws_security_group.frontend.id
  description       = "Outbound traffic (packages, SSM, TLS and API Gateway)"
  cidr_ipv4         = "0.0.0.0/0"
  ip_protocol       = "-1"
}

resource "aws_vpc_security_group_ingress_rule" "kafka_ui_http_from_internet" {
  security_group_id = aws_security_group.kafka_ui.id
  description       = "HTTP from the internet (Nginx / Certbot for Kafka UI)"
  cidr_ipv4         = "0.0.0.0/0"
  from_port         = 80
  to_port           = 80
  ip_protocol       = "tcp"
}

resource "aws_vpc_security_group_ingress_rule" "kafka_ui_https_from_internet" {
  security_group_id = aws_security_group.kafka_ui.id
  description       = "HTTPS from the internet (Nginx TLS for Kafka UI)"
  cidr_ipv4         = "0.0.0.0/0"
  from_port         = 443
  to_port           = 443
  ip_protocol       = "tcp"
}
