variable "private_subnet_cidrs" {
  description = "CIDR blocks of the private subnets allowed to reach PostgreSQL"
  type        = list(string)
}

variable "vpc_id" {
  description = "ID of the VPC that holds the security groups"
  type        = string
}

variable "monitoring_ingress_ports" {
  description = "TCP ports of the monitoring host that the Kafka and ZooKeeper hosts push telemetry to, keyed by purpose"
  type        = map(number)
}

variable "kafka_broker_port" {
  description = "TCP port of the Kafka brokers"
  type        = number
  default     = 9092
}

variable "zookeeper_port" {
  description = "TCP client port of ZooKeeper"
  type        = number
  default     = 2181
}

variable "zookeeper_scrape_ports" {
  description = "TCP ports of the ZooKeeper host scraped by Prometheus, keyed by purpose"
  type        = map(number)
  default = {
    alloy         = 12345
    node_exporter = 9100
    zookeeper_jmx = 9405
  }
}
