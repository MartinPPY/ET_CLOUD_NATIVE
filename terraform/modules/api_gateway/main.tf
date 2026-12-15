locals {
  # With the VPC link the integration targets the ALB listener and API Gateway
  # forwards the original path. Without it (public ALB fallback) the URL must
  # carry the path explicitly.
  bff_integration_uri      = var.use_vpc_link ? var.alb_listener_arn : "http://${var.alb_dns_name}/{proxy}"
  kafka_ui_integration_uri = var.use_vpc_link ? var.alb_listener_arn : "http://${var.alb_dns_name}/kafka-ui/{proxy}"
  kafka_ui_root_uri        = var.use_vpc_link ? var.alb_listener_arn : "http://${var.alb_dns_name}/kafka-ui"
  grafana_integration_uri  = var.use_vpc_link ? var.alb_listener_arn : "http://${var.alb_dns_name}/grafana/{proxy}"
  grafana_root_uri         = var.use_vpc_link ? var.alb_listener_arn : "http://${var.alb_dns_name}/grafana"
}

resource "aws_apigatewayv2_api" "main" {
  name          = "${var.name_prefix}-api"
  protocol_type = "HTTP"
  description   = "Public entry point of the BFF and Kafka UI"

  # API Gateway answers CORS preflight requests itself, before the authorizer.
  cors_configuration {
    allow_origins  = var.cors_allowed_origins
    allow_methods  = ["GET", "POST", "PUT", "DELETE", "OPTIONS"]
    allow_headers  = ["authorization", "content-type", "accept", "idempotency-key", "x-correlation-id"]
    expose_headers = ["x-correlation-id"]
    max_age        = 3600
  }

  tags = {
    Name = "${var.name_prefix}-api"
  }
}

# Validates the Entra ID access token (signature, issuer, audience, expiry)
# without a Lambda function.
resource "aws_apigatewayv2_authorizer" "entra" {
  api_id           = aws_apigatewayv2_api.main.id
  name             = "entra-id-jwt"
  authorizer_type  = "JWT"
  identity_sources = ["$request.header.Authorization"]

  jwt_configuration {
    issuer   = "https://login.microsoftonline.com/${var.entra_tenant_id}/v2.0"
    audience = [var.entra_api_client_id, "api://${var.entra_api_client_id}"]
  }
}

resource "aws_security_group" "vpc_link" {
  count = var.use_vpc_link ? 1 : 0

  name        = "apigw-vpc-link-sg"
  description = "API Gateway VPC link to the internal ALB"
  vpc_id      = var.vpc_id

  tags = {
    Name = "sg-apigw-vpc-link"
  }
}

resource "aws_vpc_security_group_egress_rule" "vpc_link_to_alb" {
  count = var.use_vpc_link ? 1 : 0

  security_group_id = aws_security_group.vpc_link[0].id
  description       = "HTTP to the internal ALB"
  cidr_ipv4         = var.vpc_cidr
  ip_protocol       = "tcp"
  from_port         = 80
  to_port           = 80
}

resource "aws_apigatewayv2_vpc_link" "main" {
  count = var.use_vpc_link ? 1 : 0

  name               = "${var.name_prefix}-vpc-link"
  security_group_ids = [aws_security_group.vpc_link[0].id]
  subnet_ids         = var.subnet_ids

  tags = {
    Name = "${var.name_prefix}-vpc-link"
  }
}

resource "aws_apigatewayv2_integration" "bff" {
  api_id                 = aws_apigatewayv2_api.main.id
  integration_type       = "HTTP_PROXY"
  integration_method     = "ANY"
  integration_uri        = local.bff_integration_uri
  connection_type        = var.use_vpc_link ? "VPC_LINK" : "INTERNET"
  connection_id          = var.use_vpc_link ? aws_apigatewayv2_vpc_link.main[0].id : null
  payload_format_version = "1.0"
  timeout_milliseconds   = 29000
}

resource "aws_apigatewayv2_integration" "kafka_ui" {
  api_id                 = aws_apigatewayv2_api.main.id
  integration_type       = "HTTP_PROXY"
  integration_method     = "ANY"
  integration_uri        = local.kafka_ui_integration_uri
  connection_type        = var.use_vpc_link ? "VPC_LINK" : "INTERNET"
  connection_id          = var.use_vpc_link ? aws_apigatewayv2_vpc_link.main[0].id : null
  payload_format_version = "1.0"
  timeout_milliseconds   = 29000
}

resource "aws_apigatewayv2_integration" "kafka_ui_root" {
  api_id                 = aws_apigatewayv2_api.main.id
  integration_type       = "HTTP_PROXY"
  integration_method     = "ANY"
  integration_uri        = local.kafka_ui_root_uri
  connection_type        = var.use_vpc_link ? "VPC_LINK" : "INTERNET"
  connection_id          = var.use_vpc_link ? aws_apigatewayv2_vpc_link.main[0].id : null
  payload_format_version = "1.0"
  timeout_milliseconds   = 29000
}

# BFF: every request needs a valid Entra ID access token.
resource "aws_apigatewayv2_route" "bff" {
  api_id             = aws_apigatewayv2_api.main.id
  route_key          = "ANY /{proxy+}"
  target             = "integrations/${aws_apigatewayv2_integration.bff.id}"
  authorization_type = "JWT"
  authorizer_id      = aws_apigatewayv2_authorizer.entra.id
}

# Kafka UI: browsers do not send a bearer token, so Kafka UI runs its own
# OAuth2 login against Entra ID. These routes are more specific than /{proxy+}.
resource "aws_apigatewayv2_route" "kafka_ui" {
  for_each = {
    root  = { key = "ANY /kafka-ui", integration = aws_apigatewayv2_integration.kafka_ui_root.id }
    proxy = { key = "ANY /kafka-ui/{proxy+}", integration = aws_apigatewayv2_integration.kafka_ui.id }
  }

  api_id             = aws_apigatewayv2_api.main.id
  route_key          = each.value.key
  target             = "integrations/${each.value.integration}"
  authorization_type = "NONE"
}

resource "aws_apigatewayv2_integration" "grafana" {
  for_each = {
    root  = local.grafana_root_uri
    proxy = local.grafana_integration_uri
  }

  api_id                 = aws_apigatewayv2_api.main.id
  integration_type       = "HTTP_PROXY"
  integration_method     = "ANY"
  integration_uri        = each.value
  connection_type        = var.use_vpc_link ? "VPC_LINK" : "INTERNET"
  connection_id          = var.use_vpc_link ? aws_apigatewayv2_vpc_link.main[0].id : null
  payload_format_version = "1.0"
  timeout_milliseconds   = 29000
}

# Grafana: like Kafka UI, it runs its own OAuth2 login against Entra ID.
resource "aws_apigatewayv2_route" "grafana" {
  for_each = {
    root  = "ANY /grafana"
    proxy = "ANY /grafana/{proxy+}"
  }

  api_id             = aws_apigatewayv2_api.main.id
  route_key          = each.value
  target             = "integrations/${aws_apigatewayv2_integration.grafana[each.key].id}"
  authorization_type = "NONE"
}

resource "aws_apigatewayv2_stage" "default" {
  api_id      = aws_apigatewayv2_api.main.id
  name        = "$default"
  auto_deploy = true

  default_route_settings {
    throttling_burst_limit = var.throttling_burst_limit
    throttling_rate_limit  = var.throttling_rate_limit
  }

  tags = {
    Name = "${var.name_prefix}-api-default"
  }
}
