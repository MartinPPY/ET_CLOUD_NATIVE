output "dns_name" {
  description = "DNS name of the ALB"
  value       = aws_lb.main.dns_name
}

output "listener_arn" {
  description = "ARN of the HTTP listener, used by the API Gateway VPC link integration"
  value       = aws_lb_listener.http.arn
}

output "security_group_id" {
  description = "Security group of the ALB"
  value       = aws_security_group.alb.id
}
