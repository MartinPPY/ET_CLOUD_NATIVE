mock_provider "aws" {}

variables {
  monitoring_ingress_ports = { loki = 3100, otlp_grpc = 4317 }
  private_subnet_cidrs     = ["10.0.10.0/24", "10.0.11.0/24"]
  vpc_id                   = "vpc-test"
}

run "security_groups" {
  command = apply

  module {
    source = "./modules/security"
  }

  assert {
    condition = (
      aws_security_group.kafka.tags.Name == "sg-kafka" &&
      aws_security_group.zookeeper.tags.Name == "sg-zookeeper" &&
      aws_security_group.kafka_ui.tags.Name == "sg-kafka-ui" &&
      aws_security_group.monitoring.tags.Name == "sg-monitoring" &&
      aws_security_group.frontend.tags.Name == "sg-frontend"
    )
    error_message = "The groups must be named sg-kafka, sg-zookeeper, sg-kafka-ui, sg-monitoring and sg-frontend."
  }

  assert {
    condition = (
      aws_vpc_security_group_ingress_rule.zookeeper_from_kafka.security_group_id == aws_security_group.zookeeper.id &&
      aws_vpc_security_group_ingress_rule.zookeeper_from_kafka.referenced_security_group_id == aws_security_group.kafka.id &&
      aws_vpc_security_group_ingress_rule.zookeeper_from_kafka.ip_protocol == "tcp" &&
      aws_vpc_security_group_ingress_rule.zookeeper_from_kafka.from_port == 2181 &&
      aws_vpc_security_group_ingress_rule.zookeeper_from_kafka.to_port == 2181
    )
    error_message = "ZooKeeper (2181) must be reachable only from the brokers."
  }

  assert {
    condition = (
      aws_vpc_security_group_ingress_rule.kafka_from_zookeeper.security_group_id == aws_security_group.kafka.id &&
      aws_vpc_security_group_ingress_rule.kafka_from_zookeeper.referenced_security_group_id == aws_security_group.zookeeper.id &&
      aws_vpc_security_group_ingress_rule.kafka_from_zookeeper.ip_protocol == "tcp" &&
      aws_vpc_security_group_ingress_rule.kafka_from_zookeeper.from_port == 9092 &&
      aws_vpc_security_group_ingress_rule.kafka_from_zookeeper.to_port == 9092
    )
    error_message = "Kafka UI on the ZooKeeper host must reach the brokers only on 9092."
  }

  assert {
    condition = alltrue([
      for rule in aws_vpc_security_group_ingress_rule.zookeeper_from_monitoring :
      rule.security_group_id == aws_security_group.zookeeper.id &&
      rule.referenced_security_group_id == aws_security_group.monitoring.id &&
      rule.ip_protocol == "tcp"
      ]) && length(aws_vpc_security_group_ingress_rule.monitoring_from_zookeeper) == length(var.monitoring_ingress_ports) && alltrue([
      for rule in aws_vpc_security_group_ingress_rule.monitoring_from_zookeeper :
      rule.security_group_id == aws_security_group.monitoring.id &&
      rule.referenced_security_group_id == aws_security_group.zookeeper.id
    ])
    error_message = "The ZooKeeper host must be scraped by and push telemetry to the monitoring host."
  }

  assert {
    condition = (
      aws_vpc_security_group_ingress_rule.kafka_from_monitoring.security_group_id == aws_security_group.kafka.id &&
      aws_vpc_security_group_ingress_rule.kafka_from_monitoring.referenced_security_group_id == aws_security_group.monitoring.id
    )
    error_message = "The monitoring group must be able to reach the Kafka group."
  }

  assert {
    condition = length(aws_vpc_security_group_ingress_rule.monitoring_from_kafka) == length(var.monitoring_ingress_ports) && alltrue([
      for key, rule in aws_vpc_security_group_ingress_rule.monitoring_from_kafka :
      rule.security_group_id == aws_security_group.monitoring.id &&
      rule.referenced_security_group_id == aws_security_group.kafka.id &&
      rule.ip_protocol == "tcp" &&
      rule.from_port == var.monitoring_ingress_ports[key] &&
      rule.to_port == var.monitoring_ingress_ports[key]
    ])
    error_message = "The Kafka group must reach the monitoring group only on the configured TCP ports."
  }

  assert {
    condition = (
      aws_vpc_security_group_ingress_rule.kafka_from_kafka.cidr_ipv4 == null &&
      aws_vpc_security_group_ingress_rule.kafka_from_monitoring.cidr_ipv4 == null &&
      aws_vpc_security_group_ingress_rule.kafka_from_zookeeper.cidr_ipv4 == null &&
      aws_vpc_security_group_ingress_rule.zookeeper_from_kafka.cidr_ipv4 == null &&
      alltrue([for rule in aws_vpc_security_group_ingress_rule.zookeeper_from_monitoring : rule.cidr_ipv4 == null]) &&
      alltrue([for rule in aws_vpc_security_group_ingress_rule.monitoring_from_kafka : rule.cidr_ipv4 == null]) &&
      alltrue([for rule in aws_vpc_security_group_ingress_rule.rds_from_private_subnets : contains(var.private_subnet_cidrs, rule.cidr_ipv4)])
    )
    error_message = "No internal group may accept traffic from outside the VPC."
  }

  assert {
    condition = (
      aws_vpc_security_group_ingress_rule.frontend_http_from_internet.security_group_id == aws_security_group.frontend.id &&
      aws_vpc_security_group_ingress_rule.frontend_http_from_internet.cidr_ipv4 == "0.0.0.0/0" &&
      aws_vpc_security_group_ingress_rule.frontend_http_from_internet.ip_protocol == "tcp" &&
      aws_vpc_security_group_ingress_rule.frontend_http_from_internet.from_port == 80 &&
      aws_vpc_security_group_ingress_rule.frontend_http_from_internet.to_port == 80 &&
      aws_vpc_security_group_ingress_rule.frontend_https_from_internet.security_group_id == aws_security_group.frontend.id &&
      aws_vpc_security_group_ingress_rule.frontend_https_from_internet.cidr_ipv4 == "0.0.0.0/0" &&
      aws_vpc_security_group_ingress_rule.frontend_https_from_internet.ip_protocol == "tcp" &&
      aws_vpc_security_group_ingress_rule.frontend_https_from_internet.from_port == 443 &&
      aws_vpc_security_group_ingress_rule.frontend_https_from_internet.to_port == 443
    )
    error_message = "The frontend security group must allow only HTTP (80) and HTTPS (443) ingress."
  }

  assert {
    condition = (
      aws_vpc_security_group_ingress_rule.monitoring_http_from_internet.security_group_id == aws_security_group.monitoring.id &&
      aws_vpc_security_group_ingress_rule.monitoring_http_from_internet.cidr_ipv4 == "0.0.0.0/0" &&
      aws_vpc_security_group_ingress_rule.monitoring_http_from_internet.ip_protocol == "tcp" &&
      aws_vpc_security_group_ingress_rule.monitoring_http_from_internet.from_port == 80 &&
      aws_vpc_security_group_ingress_rule.monitoring_http_from_internet.to_port == 80 &&
      aws_vpc_security_group_ingress_rule.monitoring_https_from_internet.security_group_id == aws_security_group.monitoring.id &&
      aws_vpc_security_group_ingress_rule.monitoring_https_from_internet.cidr_ipv4 == "0.0.0.0/0" &&
      aws_vpc_security_group_ingress_rule.monitoring_https_from_internet.ip_protocol == "tcp" &&
      aws_vpc_security_group_ingress_rule.monitoring_https_from_internet.from_port == 443 &&
      aws_vpc_security_group_ingress_rule.monitoring_https_from_internet.to_port == 443
    )
    error_message = "The monitoring security group must allow HTTP (80) and HTTPS (443) ingress from the internet."
  }

  assert {
    condition = (
      aws_vpc_security_group_ingress_rule.kafka_ui_http_from_internet.security_group_id == aws_security_group.kafka_ui.id &&
      aws_vpc_security_group_ingress_rule.kafka_ui_http_from_internet.cidr_ipv4 == "0.0.0.0/0" &&
      aws_vpc_security_group_ingress_rule.kafka_ui_http_from_internet.ip_protocol == "tcp" &&
      aws_vpc_security_group_ingress_rule.kafka_ui_http_from_internet.from_port == 80 &&
      aws_vpc_security_group_ingress_rule.kafka_ui_http_from_internet.to_port == 80 &&
      aws_vpc_security_group_ingress_rule.kafka_ui_https_from_internet.security_group_id == aws_security_group.kafka_ui.id &&
      aws_vpc_security_group_ingress_rule.kafka_ui_https_from_internet.cidr_ipv4 == "0.0.0.0/0" &&
      aws_vpc_security_group_ingress_rule.kafka_ui_https_from_internet.ip_protocol == "tcp" &&
      aws_vpc_security_group_ingress_rule.kafka_ui_https_from_internet.from_port == 443 &&
      aws_vpc_security_group_ingress_rule.kafka_ui_https_from_internet.to_port == 443
    )
    error_message = "The Kafka UI security group must allow HTTP (80) and HTTPS (443) ingress from the internet."
  }
}
