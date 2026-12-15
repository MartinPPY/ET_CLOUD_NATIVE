// Shared AWS SDK v3 clients. Credentials come from the default provider chain
// (AWS Academy credentials in ~/.aws/credentials or AWS_* environment variables).
import { EC2Client } from '@aws-sdk/client-ec2';
import { S3Client } from '@aws-sdk/client-s3';
import { SSMClient } from '@aws-sdk/client-ssm';

export function createClients(region) {
  return {
    ec2: new EC2Client({ region }),
    s3: new S3Client({ region }),
    ssm: new SSMClient({ region }),
  };
}
