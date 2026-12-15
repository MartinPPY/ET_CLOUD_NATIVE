output "frontend_security_group_id" {
  description = "ID of the frontend security group (sg-frontend)"
  value       = aws_security_group.frontend.id

  depends_on = [aws_vpc_security_group_egress_rule.frontend]
}

output "kafka_security_group_id" {
  description = "ID of the Kafka security group (sg-kafka)"
  value       = aws_security_group.kafka.id

  # Instances need the egress rule before their first boot.
  depends_on = [aws_vpc_security_group_egress_rule.kafka]
}

output "kafka_ui_security_group_id" {
  description = "ID of the Kafka UI web security group (sg-kafka-ui)"
  value       = aws_security_group.kafka_ui.id
}

output "zookeeper_security_group_id" {
  description = "ID of the ZooKeeper / Kafka UI security group (sg-zookeeper)"
  value       = aws_security_group.zookeeper.id

  depends_on = [aws_vpc_security_group_egress_rule.zookeeper]
}

output "monitoring_security_group_id" {
  description = "ID of the monitoring security group (sg-monitoring)"
  value       = aws_security_group.monitoring.id

  depends_on = [aws_vpc_security_group_egress_rule.monitoring]
}

output "rds_security_group_id" {
  description = "ID of the database security group (sg-rds)"
  value       = aws_security_group.rds.id
}
