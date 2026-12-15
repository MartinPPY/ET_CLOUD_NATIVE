#!/bin/sh
# Renders prometheus.yml with the private IPs of the EC2 hosts and starts Prometheus.
set -eu

: "${EC2_ZOOKEEPER_PRIVATE_IP:?define EC2_ZOOKEEPER_PRIVATE_IP}"
: "${EC2_BROKER_1_PRIVATE_IP:?define EC2_BROKER_1_PRIVATE_IP}"
: "${EC2_BROKER_2_PRIVATE_IP:?define EC2_BROKER_2_PRIVATE_IP}"
: "${EC2_MONITORING_PRIVATE_IP:?define EC2_MONITORING_PRIVATE_IP}"

sed \
  -e "s|\${EC2_ZOOKEEPER_PRIVATE_IP}|${EC2_ZOOKEEPER_PRIVATE_IP}|g" \
  -e "s|\${EC2_BROKER_1_PRIVATE_IP}|${EC2_BROKER_1_PRIVATE_IP}|g" \
  -e "s|\${EC2_BROKER_2_PRIVATE_IP}|${EC2_BROKER_2_PRIVATE_IP}|g" \
  -e "s|\${EC2_MONITORING_PRIVATE_IP}|${EC2_MONITORING_PRIVATE_IP}|g" \
  /etc/prometheus/prometheus.yml > /tmp/prometheus.yml

if grep -q '\${[A-Z0-9_]*}' /tmp/prometheus.yml; then
  echo "Prometheus config still contains an unresolved target variable" >&2
  exit 1
fi

exec /bin/prometheus \
  --config.file=/tmp/prometheus.yml \
  "$@"
