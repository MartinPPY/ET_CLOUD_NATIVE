#!/bin/bash
# Installs the SSM agent, Docker Engine, Docker Compose, Nginx and Certbot on Debian.
# Private instances download packages through the NAT gateway; public instances
# use the public subnet internet gateway.
set -euxo pipefail
export DEBIAN_FRONTEND=noninteractive

# The network and the package repositories may not be ready right after boot.
retry() {
  for attempt in {1..10}; do
    "$@" && return 0
    sleep 15
  done
  return 1
}

retry apt-get update
retry apt-get install -y ca-certificates curl

# SSM agent first, so the instance stays reachable if a later step fails. Debian
# images do not include it.
retry curl -fsSL -o /tmp/amazon-ssm-agent.deb \
  https://s3.amazonaws.com/ec2-downloads-windows/SSMAgent/latest/debian_amd64/amazon-ssm-agent.deb
retry apt-get install -y /tmp/amazon-ssm-agent.deb
systemctl enable --now amazon-ssm-agent

# Docker's official apt repository.
install -m 0755 -d /etc/apt/keyrings
retry curl -fsSL -o /etc/apt/keyrings/docker.asc https://download.docker.com/linux/debian/gpg
chmod a+r /etc/apt/keyrings/docker.asc
cat >/etc/apt/sources.list.d/docker.sources <<EOF
Types: deb
URIs: https://download.docker.com/linux/debian
Suites: $(. /etc/os-release && echo "$VERSION_CODENAME")
Components: stable
Architectures: $(dpkg --print-architecture)
Signed-By: /etc/apt/keyrings/docker.asc
EOF

retry apt-get update
retry apt-get install -y docker-ce docker-ce-cli containerd.io docker-buildx-plugin docker-compose-plugin
systemctl enable --now docker
usermod -aG docker admin

# Nginx web server / reverse proxy and Certbot TLS plugin.
retry apt-get install -y nginx certbot python3-certbot-nginx
systemctl enable --now nginx
