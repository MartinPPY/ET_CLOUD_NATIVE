# Runs against a mocked AWS provider: no credentials needed, nothing is created.
mock_provider "aws" {}

override_data {
  target = data.aws_availability_zones.available
  values = {
    names = ["us-east-1a", "us-east-1b", "us-east-1c"]
  }
}

variables {
  name_prefix          = "test"
  private_subnet_cidrs = ["10.0.10.0/24", "10.0.11.0/24"]
  public_subnet_cidrs  = ["10.0.0.0/24", "10.0.1.0/24"]
  vpc_cidr             = "10.0.0.0/16"
}

run "network_layout" {
  command = apply

  module {
    source = "./modules/network"
  }

  assert {
    condition     = toset(keys(aws_subnet.public)) == toset(["us-east-1a", "us-east-1b"])
    error_message = "Expected one public subnet in each of the first two availability zones."
  }

  assert {
    condition     = toset(keys(aws_subnet.private)) == toset(["us-east-1a", "us-east-1b"])
    error_message = "Expected one private subnet in each of the first two availability zones."
  }

  assert {
    condition     = alltrue([for subnet in aws_subnet.public : subnet.map_public_ip_on_launch])
    error_message = "Public subnets must assign public IPs."
  }

  assert {
    condition     = alltrue([for subnet in aws_subnet.private : subnet.map_public_ip_on_launch != true])
    error_message = "Private subnets must not assign public IPs."
  }

  assert {
    condition     = aws_nat_gateway.main.subnet_id == aws_subnet.public["us-east-1a"].id
    error_message = "The NAT gateway must live in a public subnet."
  }

  assert {
    condition     = aws_route.private_nat.nat_gateway_id == aws_nat_gateway.main.id
    error_message = "The private default route must go through the NAT gateway."
  }

  assert {
    condition     = aws_route.public_internet.gateway_id == aws_internet_gateway.main.id
    error_message = "The public default route must go through the internet gateway."
  }
}
