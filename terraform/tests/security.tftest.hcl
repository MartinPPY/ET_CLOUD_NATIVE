mock_provider "aws" {}

variables {
  private_subnet_cidrs = ["10.0.10.0/24", "10.0.11.0/24"]
  vpc_id               = "vpc-test"
}

run "security_groups" {
  command = apply

  module {
    source = "./modules/security"
  }

  assert {
    condition     = aws_security_group.kafka.tags.Name == "sg-kafka" && aws_security_group.monitoring.tags.Name == "sg-monitoring"
    error_message = "The groups must be named sg-kafka and sg-monitoring."
  }

  assert {
    condition = (
      aws_vpc_security_group_ingress_rule.kafka_from_monitoring.security_group_id == aws_security_group.kafka.id &&
      aws_vpc_security_group_ingress_rule.kafka_from_monitoring.referenced_security_group_id == aws_security_group.monitoring.id
    )
    error_message = "The monitoring group must be able to reach the Kafka group."
  }

  assert {
    condition = (
      aws_vpc_security_group_ingress_rule.kafka_from_kafka.cidr_ipv4 == null &&
      aws_vpc_security_group_ingress_rule.kafka_from_monitoring.cidr_ipv4 == null &&
      alltrue([for rule in aws_vpc_security_group_ingress_rule.rds_from_private_subnets : contains(var.private_subnet_cidrs, rule.cidr_ipv4)])
    )
    error_message = "No group may accept traffic from outside the VPC."
  }
}
