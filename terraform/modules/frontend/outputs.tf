output "bucket_name" {
  description = "Name of the frontend bucket"
  value       = aws_s3_bucket.frontend.bucket
}

output "distribution_id" {
  description = "ID of the CloudFront distribution (for cache invalidations)"
  value       = aws_cloudfront_distribution.frontend.id
}

output "url" {
  description = "HTTPS URL of the frontend"
  value       = "https://${aws_cloudfront_distribution.frontend.domain_name}"
}
