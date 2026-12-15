// Packs deploy/ and frontend/ into a tarball and hands it (plus the rendered .env files) to the
// instances through S3 presigned URLs, so the hosts need neither git nor the AWS CLI.
import { spawn } from 'node:child_process';
import { createWriteStream } from 'node:fs';
import { readFile, stat } from 'node:fs/promises';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { pipeline } from 'node:stream/promises';
import {
  DeleteObjectsCommand,
  GetObjectCommand,
  ListObjectsV2Command,
  PutObjectCommand,
} from '@aws-sdk/client-s3';
import { getSignedUrl } from '@aws-sdk/s3-request-presigner';

const BUNDLE_PATHS = ['deploy', 'frontend'];
const EXCLUDES = ['node_modules', 'dist', 'coverage', '.env', '*.local'];
const URL_TTL_SECONDS = 3600;

// Writes the archive to stdout and lets Node save it, so the same call works with GNU tar and bsdtar
// (GNU tar misreads Windows absolute paths such as C:\... as remote hosts).
export async function createBundle(repoRoot) {
  const output = join(tmpdir(), `et-deploy-${Date.now()}.tgz`);
  const args = ['-czf', '-', ...EXCLUDES.map((pattern) => `--exclude=${pattern}`), ...BUNDLE_PATHS];
  const tar = spawn('tar', args, { cwd: repoRoot, stdio: ['ignore', 'pipe', 'pipe'] });

  let stderr = '';
  tar.stderr.on('data', (chunk) => { stderr += chunk; });
  const exited = new Promise((resolve, reject) => {
    tar.on('error', reject);
    tar.on('close', (code) => (code === 0 ? resolve() : reject(new Error(`tar exited with ${code}: ${stderr.trim()}`))));
  });

  await Promise.all([pipeline(tar.stdout, createWriteStream(output)), exited]);
  const { size } = await stat(output);
  return { path: output, size };
}

export function createRun(s3, bucket) {
  const prefix = `runs/${new Date().toISOString().replace(/[:.]/g, '-')}/`;
  const keyOf = (name) => `${prefix}${name}`;

  return {
    prefix,
    async uploadFile(name, path) {
      await s3.send(new PutObjectCommand({ Bucket: bucket, Key: keyOf(name), Body: await readFile(path) }));
      return this.urlOf(name);
    },
    async uploadText(name, text) {
      await s3.send(new PutObjectCommand({ Bucket: bucket, Key: keyOf(name), Body: text, ContentType: 'text/plain' }));
      return this.urlOf(name);
    },
    urlOf(name) {
      return getSignedUrl(s3, new GetObjectCommand({ Bucket: bucket, Key: keyOf(name) }), { expiresIn: URL_TTL_SECONDS });
    },
    async cleanup() {
      const { Contents = [] } = await s3.send(new ListObjectsV2Command({ Bucket: bucket, Prefix: prefix }));
      if (Contents.length === 0) return 0;
      await s3.send(new DeleteObjectsCommand({
        Bucket: bucket,
        Delete: { Objects: Contents.map(({ Key }) => ({ Key })), Quiet: true },
      }));
      return Contents.length;
    },
  };
}
