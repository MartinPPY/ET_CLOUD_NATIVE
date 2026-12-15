# AWS rejects group names that start with "sg-", so the requested names
# (sg-kafka, sg-monitoring) are applied as Name tags.
resource "aws_security_group" "kafka" {
  name        = "kafka-sg"
  description = "Kafka and ZooKeeper hosts"
  vpc_id      = var.vpc_id

  tags = {
    Name = "sg-kafka"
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

resource "aws_vpc_security_group_ingress_rule" "monitoring_from_kafka" {
  for_each = var.monitoring_ingress_ports

  security_group_id            = aws_security_group.monitoring.id
  description                  = "Telemetry pushed by Kafka and ZooKeeper hosts (${each.key})"
  referenced_security_group_id = aws_security_group.kafka.id
  ip_protocol                  = "tcp"
  from_port                    = each.value
  to_port                      = each.value
}

resource "aws_vpc_security_group_egress_rule" "kafka" {
  security_group_id = aws_security_group.kafka.id
  description       = "Outbound traffic (packages and SSM through the NAT gateway)"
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
