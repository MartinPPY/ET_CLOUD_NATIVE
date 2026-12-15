// Prometheus, Loki and Grafana on ec2-monitoring (deploy/monitoring).
import { hostnameOf } from '../lib/config.js';
import { HOSTS } from '../lib/instances.js';
import { inDir, waitHealthy, waitHttp } from './shell.js';
import { configureNginx } from './tls.js';

export const hosts = [HOSTS.monitoring];

export async function envFiles(ctx) {
  const { env } = ctx.config;
  const ip = (name) => ctx.instances.get(name).privateIp;
  return [{
    host: HOSTS.monitoring,
    name: 'monitoring.env',
    dest: 'deploy/monitoring/.env',
    text: await ctx.renderExample('monitoring', {
      EC2_ZOOKEEPER_PRIVATE_IP: ip(HOSTS.zookeeper),
      EC2_BROKER_1_PRIVATE_IP: ip(HOSTS.broker1),
      EC2_BROKER_2_PRIVATE_IP: ip(HOSTS.broker2),
      EC2_MONITORING_PRIVATE_IP: ip(HOSTS.monitoring),
      AWS_REGION: env.AWS_REGION,
      GRAFANA_ROOT_URL: env.GRAFANA_ROOT_URL,
      GRAFANA_ADMIN_USER: env.GRAFANA_ADMIN_USER,
      GRAFANA_ADMIN_PASSWORD: env.GRAFANA_ADMIN_PASSWORD,
    }),
  }];
}

export async function deploy(ctx) {
  const instance = ctx.instances.get(HOSTS.monitoring);
  const log = ctx.logger('monitoring');

  await ctx.runRemote(instance, [
    ...inDir('deploy/monitoring', 'docker compose pull --quiet', 'docker compose up -d --remove-orphans'),
    ...waitHttp('http://127.0.0.1:3100/ready', 'loki'),
    ...waitHealthy('et-grafana'),
    'docker compose ps',
  ], { label: 'docker compose up (monitoring)', log });

  await configureNginx(ctx, instance, {
    confPath: 'deploy/monitoring/nginx/ec2-monitoring.conf',
    siteName: 'ec2-monitoring',
    domain: hostnameOf(ctx.config.env.GRAFANA_ROOT_URL),
  });
}
