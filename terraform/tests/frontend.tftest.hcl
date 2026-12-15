mock_provider "aws" {
  mock_data "aws_iam_policy_document" {
    defaults = {
      json = "{}"
    }
  }
}

variables {
  bucket_name = "et-cloud-native-frontend"
  name_prefix = "et-sales"
}

run "private_bucket_behind_cloudfront" {
  command = apply

  module {
    source = "./modules/frontend"
  }

  assert {
    condition     = aws_s3_bucket.frontend.bucket == "et-cloud-native-frontend" && aws_s3_bucket.frontend.force_destroy
    error_message = "The bucket must be et-cloud-native-frontend and removable by destroy."
  }

  assert {
    condition = (
      aws_s3_bucket_public_access_block.frontend.block_public_acls &&
      aws_s3_bucket_public_access_block.frontend.block_public_policy &&
      aws_s3_bucket_public_access_block.frontend.ignore_public_acls &&
      aws_s3_bucket_public_access_block.frontend.restrict_public_buckets
    )
    error_message = "The bucket must not be public."
  }

  assert {
    condition = (
      aws_cloudfront_distribution.frontend.default_cache_behavior[0].viewer_protocol_policy == "redirect-to-https" &&
      one(aws_cloudfront_distribution.frontend.origin).origin_access_control_id == aws_cloudfront_origin_access_control.frontend.id
    )
    error_message = "CloudFront must serve the bucket over HTTPS through the origin access control."
  }
}
