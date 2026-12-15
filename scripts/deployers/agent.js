// Telemetry agent (Alloy + node-exporter, deploy/agent) on the Kafka hosts and ec2-monitoring.
import { HOSTS } from '../lib/instances.js';
import { inDir } from './shell.js';

export const hosts = [HOSTS.zookeeper, HOSTS.broker1, HOSTS.broker2, HOSTS.monitoring];

export async function envFiles(ctx) {
  const lokiUrl = `http://${ctx.instances.get(HOSTS.monitoring).privateIp}:3100/loki/api/v1/push`;
  return Promise.all(hosts.map(async (host) => ({
    host,
    name: `agent-${host}.env`,
    dest: 'deploy/agent/.env',
    text: await ctx.renderExample('agent', { NODE_NAME: host, LOKI_URL: lokiUrl }),
  })));
}

export async function deploy(ctx) {
  const log = ctx.logger('agent');
  await Promise.all(hosts.map((host) => ctx.runRemote(
    ctx.instances.get(host),
    [...inDir('deploy/agent', 'docker compose pull --quiet', 'docker compose up -d --remove-orphans'), 'docker compose ps'],
    { label: 'docker compose up (agent)', log },
  )));
}
