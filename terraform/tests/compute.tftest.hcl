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
}

run "hosts" {
  command = apply

  assert {
    condition     = toset(keys(module.compute.instances)) == toset(["ec2-zookeeper", "ec2-broker-2", "ec2-monitoring"])
    error_message = "Expected the three requested instances."
  }

  assert {
    condition = alltrue([
      for name in ["ec2-zookeeper", "ec2-broker-2"] :
      toset(module.compute.instances[name].security_group_ids) == toset([module.security.kafka_security_group_id])
    ])
    error_message = "ZooKeeper and the broker must share the Kafka security group."
  }

  assert {
    condition     = toset(module.compute.instances["ec2-monitoring"].security_group_ids) == toset([module.security.monitoring_security_group_id])
    error_message = "The monitoring host must use its own security group."
  }

  assert {
    condition = alltrue([
      for host in module.compute.instances : contains(values(module.network.private_subnet_ids), host.subnet_id)
    ])
    error_message = "Every instance must live in a private subnet."
  }

  assert {
    condition = alltrue(flatten([
      for host in module.compute.instances : [
        for package in ["amazon-ssm-agent.deb", "docker-ce", "docker-compose-plugin"] : strcontains(host.user_data, package)
      ]
    ]))
    error_message = "Every instance must install the SSM agent, Docker and Docker Compose on boot."
  }

  assert {
    condition     = contains(data.aws_ami.debian.owners, "136693071363")
    error_message = "The AMI must be an official Debian image."
  }
}
