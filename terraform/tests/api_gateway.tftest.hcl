mock_provider "aws" {}

variables {
  alb_dns_name         = "internal-et-sales-alb.us-east-1.elb.amazonaws.com"
  alb_listener_arn     = "arn:aws:elasticloadbalancing:us-east-1:123456789012:listener/app/et-sales-alb/0123456789abcdef/0123456789abcdef"
  cors_allowed_origins = ["https://d111111abcdef8.cloudfront.net"]
  entra_api_client_id  = "11111111-1111-1111-1111-111111111111"
  entra_tenant_id      = "22222222-2222-2222-2222-222222222222"
  name_prefix          = "et-sales"
  subnet_ids           = ["subnet-a", "subnet-b"]
  vpc_cidr             = "10.0.0.0/16"
  vpc_id               = "vpc-test"
}

run "jwt_and_vpc_link" {
  command = apply

  module {
    source = "./modules/api_gateway"
  }

  assert {
    condition = (
      aws_apigatewayv2_api.main.protocol_type == "HTTP" &&
      aws_apigatewayv2_authorizer.entra.authorizer_type == "JWT" &&
      aws_apigatewayv2_authorizer.entra.jwt_configuration[0].issuer == "https://login.microsoftonline.com/${var.entra_tenant_id}/v2.0" &&
      contains(aws_apigatewayv2_authorizer.entra.jwt_configuration[0].audience, var.entra_api_client_id)
    )
    error_message = "The HTTP API must validate Entra ID tokens with a JWT authorizer."
  }

  assert {
    condition = (
      aws_apigatewayv2_route.bff.route_key == "ANY /{proxy+}" &&
      aws_apigatewayv2_route.bff.authorization_type == "JWT" &&
      aws_apigatewayv2_route.bff.authorizer_id == aws_apigatewayv2_authorizer.entra.id
    )
    error_message = "Every BFF request must go through the JWT authorizer."
  }

  assert {
    condition = alltrue([
      for route in aws_apigatewayv2_route.kafka_ui : route.authorization_type == "NONE" && startswith(route.route_key, "ANY /kafka-ui")
    ])
    error_message = "Kafka UI routes must skip the JWT authorizer (Kafka UI runs its own Entra ID login)."
  }

  assert {
    condition = (
      toset([for route in aws_apigatewayv2_route.grafana : route.route_key]) == toset(["ANY /grafana", "ANY /grafana/{proxy+}"]) &&
      alltrue([for route in aws_apigatewayv2_route.grafana : route.authorization_type == "NONE"]) &&
      alltrue([for integration in aws_apigatewayv2_integration.grafana : integration.connection_type == "VPC_LINK"])
    )
    error_message = "Grafana routes must reach the ALB through the VPC link and skip the JWT authorizer."
  }

  assert {
    condition = (
      aws_apigatewayv2_integration.bff.connection_type == "VPC_LINK" &&
      aws_apigatewayv2_integration.bff.connection_id == aws_apigatewayv2_vpc_link.main[0].id &&
      aws_apigatewayv2_integration.bff.integration_uri == var.alb_listener_arn
    )
    error_message = "The BFF integration must reach the internal ALB through the VPC link."
  }

  assert {
    condition     = toset(aws_apigatewayv2_api.main.cors_configuration[0].allow_origins) == toset(var.cors_allowed_origins)
    error_message = "CORS must allow only the configured origins."
  }
}
