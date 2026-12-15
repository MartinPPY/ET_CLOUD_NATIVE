// ZooKeeper + Kafka UI on ec2-zookeeper (public subnet) and one broker on each of ec2-broker-1 and
// ec2-broker-2 (private subnets, one per AZ), then the topics.
import { hostnameOf } from '../lib/config.js';
import { HOSTS } from '../lib/instances.js';
import { inDir, waitHealthy } from './shell.js';
import { configureNginx } from './tls.js';

// Broker id of each broker host (KAFKA_BROKER_ID in deploy/broker/.env).
export const BROKERS = [
  { host: HOSTS.broker1, id: 1 },
  { host: HOSTS.broker2, id: 2 },
];

export const hosts = [HOSTS.zookeeper, ...BROKERS.map(({ host }) => host)];

export async function envFiles(ctx) {
  const { env } = ctx.config;
  const ip = (name) => ctx.instances.get(name).privateIp;
  const zookeeperEnv = {
    host: HOSTS.zookeeper,
    name: 'zookeeper.env',
    dest: 'deploy/zookeeper/.env',
    text: await ctx.renderExample('zookeeper', {
      EC2_BROKER_1_PRIVATE_IP: ip(HOSTS.broker1),
      EC2_BROKER_2_PRIVATE_IP: ip(HOSTS.broker2),
      KAFKA_UI_USER: env.KAFKA_UI_USER,
      KAFKA_UI_PASSWORD: env.KAFKA_UI_PASSWORD,
    }),
  };
  const brokerEnvs = await Promise.all(BROKERS.map(async ({ host, id }) => ({
    host,
    name: `broker-${id}.env`,
    dest: 'deploy/broker/.env',
    text: await ctx.renderExample('broker', {
      KAFKA_BROKER_ID: String(id),
      BROKER_PRIVATE_IP: ip(host),
      EC2_ZOOKEEPER_PRIVATE_IP: ip(HOSTS.zookeeper),
    }),
  })));
  return [zookeeperEnv, ...brokerEnvs];
}

export async function deploy(ctx) {
  const zookeeper = ctx.instances.get(HOSTS.zookeeper);
  const log = ctx.logger('kafka');
  const up = ['docker compose pull --quiet --ignore-buildable', 'docker compose up -d --remove-orphans'];

  // ZooKeeper first (--remove-orphans also drops the broker that used to run on this host).
  await ctx.runRemote(zookeeper, [...inDir('deploy/zookeeper', ...up), ...waitHealthy('et-zookeeper')], {
    label: 'docker compose up (zookeeper + kafka ui)',
    log,
  });

  // Both brokers start in parallel once ZooKeeper is healthy.
  await Promise.all(BROKERS.map(({ host, id }) => ctx.runRemote(
    ctx.instances.get(host),
    [...inDir('deploy/broker', ...up), ...waitHealthy(`et-kafka-broker-${id}`)],
    { label: `docker compose up (broker ${id})`, log },
  )));

  // kafka-init runs next to Kafka UI and reaches the brokers through sg-kafka (9092 from sg-zookeeper).
  await ctx.runRemote(zookeeper, inDir(
    'deploy/zookeeper',
    'docker compose --profile init run --rm kafka-init',
  ), { label: 'create kafka topics', log });

  await configureNginx(ctx, zookeeper, {
    confPath: 'deploy/zookeeper/nginx/ec2-zookeeper.conf',
    siteName: 'ec2-zookeeper',
    domain: hostnameOf(ctx.config.env.KAFKA_UI_URL),
  });
}
