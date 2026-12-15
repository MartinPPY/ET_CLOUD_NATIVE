#!/usr/bin/env node
// Deploys the EC2 workloads of the project: monitoring, Kafka (ZooKeeper + Kafka UI and brokers 1 and 2), frontend and the
// telemetry agents. Usage: npm run deploy -- [--only=monitoring,kafka,frontend,agent] [--no-tls] [--no-generator] [--dry-run]
import { readFile, rm } from 'node:fs/promises';
import { join } from 'node:path';
import { createClients } from './lib/aws.js';
import { createBundle, createRun } from './lib/bundle.js';
import { loadConfig, REPO_ROOT } from './lib/config.js';
import { renderEnv } from './lib/env-file.js';
import { findInstances, HOSTS } from './lib/instances.js';
import { createLogger } from './lib/logger.js';
import { createRemote } from './lib/ssm.js';
import * as agent from './deployers/agent.js';
import * as frontend from './deployers/frontend.js';
import * as kafka from './deployers/kafka.js';
import * as monitoring from './deployers/monitoring.js';
import { prepareHost } from './deployers/prepare.js';

const DEPLOYERS = { monitoring, kafka, frontend, agent };
const log = createLogger('main');

let config;
try {
  config = loadConfig();
} catch (error) {
  log.error(error.message);
  process.exit(1);
}
if (config.usage) {
  console.log(config.usage);
  process.exit(0);
}

const selected = Object.entries(DEPLOYERS).filter(([target]) => config.targets.has(target));
log.info(`targets: ${selected.map(([target]) => target).join(', ')}${config.tls ? ' (with TLS)' : ''}${config.dryRun ? ' [dry-run]' : ''}`);
if (!config.tls) {
  log.warn('TLS disabled (--no-tls): Nginx sites are installed over HTTP and Certbot will not run');
}
if (config.targets.has('kafka') && !config.generator) {
  log.warn('sales generator disabled (--no-generator): it will be stopped on ec2-broker-1');
}

const clients = createClients(config.env.AWS_REGION);
const ctx = {
  config,
  logger: createLogger,
  runRemote: createRemote(clients.ssm, { dryRun: config.dryRun }),
  // The .env files are rendered from the versioned deploy/<service>/.env.example templates.
  renderExample: async (service, overrides) =>
    renderEnv(await readFile(join(REPO_ROOT, 'deploy', service, '.env.example'), 'utf8'), overrides),
};

// Private IPs of every host are needed by the .env files even when only one target is deployed.
ctx.instances = await findInstances(clients.ec2, Object.values(HOSTS));
for (const { name, id, privateIp } of ctx.instances.values()) {
  log.info(`${name}: ${id} (${privateIp})`);
}

const envFiles = (await Promise.all(selected.map(([, deployer]) => deployer.envFiles(ctx)))).flat();
const hosts = [...new Set(selected.flatMap(([, deployer]) => deployer.hosts))];

const bundle = await createBundle(REPO_ROOT);
log.info(`bundle created: ${(bundle.size / 1024 / 1024).toFixed(1)} MiB, ${envFiles.length} .env file(s) rendered`);

const run = createRun(clients.s3, config.env.S3_BUCKET);
const results = [];
let failed = false;

try {
  if (config.dryRun) {
    ctx.bundleUrl = 'https://example.invalid/bundle.tgz';
    for (const file of envFiles) file.url = `https://example.invalid/${file.name}`;
  } else {
    log.info(`uploading to s3://${config.env.S3_BUCKET}/${run.prefix}`);
    ctx.bundleUrl = await run.uploadFile('bundle.tgz', bundle.path);
    await Promise.all(envFiles.map(async (file) => { file.url = await run.uploadText(file.name, file.text); }));
  }

  await Promise.all(hosts.map((host) => prepareHost(
    ctx,
    ctx.instances.get(host),
    envFiles.filter((file) => file.host === host),
  )));

  const deployTarget = async (target, deployer) => {
    const started = Date.now();
    try {
      await deployer.deploy(ctx);
      results.push({ target, status: 'OK', seconds: (Date.now() - started) / 1000 });
    } catch (error) {
      failed = true;
      results.push({ target, status: 'FAIL', seconds: (Date.now() - started) / 1000, error: error.message });
      createLogger(target).error(error.message);
    }
  };

  // The agents ship logs to Loki, so they go after monitoring; the rest is independent.
  await Promise.all(selected.filter(([target]) => target !== 'agent').map(([target, deployer]) => deployTarget(target, deployer)));
  if (config.targets.has('agent')) {
    await deployTarget('agent', agent);
  }
} catch (error) {
  failed = true;
  log.error(error.message);
} finally {
  await rm(bundle.path, { force: true });
  if (!config.dryRun) {
    try {
      const deleted = await run.cleanup();
      log.info(`removed ${deleted} object(s) from s3://${config.env.S3_BUCKET}/${run.prefix}`);
    } catch (error) {
      log.warn(`could not clean s3://${config.env.S3_BUCKET}/${run.prefix}: ${error.message}`);
    }
  }
}

if (results.length > 0) {
  console.table(results.map(({ target, status, seconds, error }) => ({ target, status, seconds: seconds.toFixed(0), error: error ?? '' })));
}
process.exitCode = failed ? 1 : 0;
