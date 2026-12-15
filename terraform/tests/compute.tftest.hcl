# Runs the whole root configuration to check how the modules are wired.
mock_provider "aws" {
  # Values validated as ARNs or JSON must look real under the mock provider.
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

  mock_data "aws_iam_policy_document" {
    defaults = {
      json = "{}"
    }
  }
}

override_data {
  target = module.network.data.aws_availability_zones.available
  values = {
    names = ["us-east-1a", "us-east-1b"]
  }
}

# Values validated as ARNs or read by index must look real under the mock provider.
override_data {
  target = data.aws_iam_role.lab
  values = {
    arn = "arn:aws:iam::123456789012:role/LabRole"
  }
}

override_data {
  target = data.aws_eip.frontend[0]
  values = {
    id        = "eipalloc-0123456789abcdef0"
    public_ip = "44.200.10.20"
  }
}

override_data {
  target = data.aws_eip.monitoring[0]
  values = {
    id        = "eipalloc-0123456789abcdef1"
    public_ip = "44.200.10.21"
  }
}

override_data {
  target = data.aws_eip.zookeeper[0]
  values = {
    id        = "eipalloc-0123456789abcdef2"
    public_ip = "44.200.10.22"
  }
}

override_resource {
  target = module.eks.aws_eks_node_group.main
  values = {
    resources = [{ autoscaling_groups = [{ name = "eks-node-group-asg" }], remote_access_security_group_id = "" }]
  }
}

variables {
  db_password         = "test-only-password"
  entra_api_client_id = "11111111-1111-1111-1111-111111111111"
  entra_tenant_id     = "22222222-2222-2222-2222-222222222222"
  frontend_eip        = "44.200.10.20"
  frontend_url        = "https://app.example.com"
  monitoring_eip      = "44.200.10.21"
  monitoring_url      = "https://monitoring.example.com"
  zookeeper_eip       = "44.200.10.22"
  zookeeper_url       = "https://kafka.example.com"
}

run "hosts" {
  command = apply

  assert {
    condition     = toset(keys(module.compute.instances)) == toset(["ec2-zookeeper", "ec2-broker-1", "ec2-broker-2", "ec2-monitoring", "ec2-frontend"])
    error_message = "Expected the five requested instances."
  }

  assert {
    condition = (
      toset(module.compute.instances["ec2-zookeeper"].security_group_ids) == toset([
        module.security.zookeeper_security_group_id,
        module.security.kafka_ui_security_group_id,
      ]) &&
      alltrue([
        for name in ["ec2-broker-1", "ec2-broker-2"] :
        toset(module.compute.instances[name].security_group_ids) == toset([module.security.kafka_security_group_id])
      ])
    )
    error_message = "ec2-zookeeper must use sg-zookeeper + sg-kafka-ui, while both brokers use only sg-kafka."
  }

  assert {
    condition     = toset(module.compute.instances["ec2-monitoring"].security_group_ids) == toset([module.security.monitoring_security_group_id])
    error_message = "The monitoring host must use its own security group."
  }

  assert {
    condition     = toset(module.compute.instances["ec2-frontend"].security_group_ids) == toset([module.security.frontend_security_group_id])
    error_message = "The frontend host must use the HTTP/HTTPS security group."
  }

  assert {
    condition = alltrue([
      for name in ["ec2-broker-1", "ec2-broker-2"] :
      contains(values(module.network.private_subnet_ids), module.compute.instances[name].subnet_id) &&
      !module.compute.instances[name].associate_public_ip_address
    ])
    error_message = "Both brokers must live in private subnets without a public IP."
  }

  assert {
    condition     = module.compute.instances["ec2-broker-1"].subnet_id != module.compute.instances["ec2-broker-2"].subnet_id
    error_message = "The brokers must be spread across both private subnets (one per availability zone)."
  }

  assert {
    condition = alltrue([
      for name in ["ec2-frontend", "ec2-monitoring", "ec2-zookeeper"] :
      contains(values(module.network.public_subnet_ids), module.compute.instances[name].subnet_id) &&
      module.compute.instances[name].associate_public_ip_address
    ])
    error_message = "ec2-frontend, ec2-monitoring and ec2-zookeeper must live in public subnets with a public IP."
  }

  assert {
    condition = (
      length(aws_eip_association.frontend) == 1 &&
      aws_eip_association.frontend[0].allocation_id == "eipalloc-0123456789abcdef0" &&
      aws_eip_association.frontend[0].instance_id == module.compute.instances["ec2-frontend"].id &&
      length(aws_eip_association.monitoring) == 1 &&
      aws_eip_association.monitoring[0].allocation_id == "eipalloc-0123456789abcdef1" &&
      aws_eip_association.monitoring[0].instance_id == module.compute.instances["ec2-monitoring"].id &&
      length(aws_eip_association.zookeeper) == 1 &&
      aws_eip_association.zookeeper[0].allocation_id == "eipalloc-0123456789abcdef2" &&
      aws_eip_association.zookeeper[0].instance_id == module.compute.instances["ec2-zookeeper"].id
    )
    error_message = "The existing frontend, monitoring and zookeeper Elastic IPs must be associated with their instances."
  }

  assert {
    condition = (
      output.frontend_url == "https://app.example.com" &&
      output.frontend_public_ip == "44.200.10.20" &&
      output.monitoring_url == "https://monitoring.example.com" &&
      output.grafana_url == "https://monitoring.example.com" &&
      output.monitoring_public_ip == "44.200.10.21" &&
      output.kafka_ui_url == "https://kafka.example.com" &&
      output.zookeeper_public_ip == "44.200.10.22"
    )
    error_message = "Frontend, monitoring and zookeeper outputs must expose the configured URLs and Elastic IPs."
  }

  assert {
    condition = alltrue(flatten([
      for host in module.compute.instances : [
        for package in ["amazon-ssm-agent.deb", "docker-ce", "docker-compose-plugin", "nginx", "certbot", "python3-certbot-nginx"] : strcontains(host.user_data, package)
      ]
    ]))
    error_message = "Every instance must install the SSM agent, Docker, Docker Compose, Nginx and Certbot on boot."
  }

  assert {
    condition     = contains(data.aws_ami.debian.owners, "136693071363")
    error_message = "The AMI must be an official Debian image."
  }
}
