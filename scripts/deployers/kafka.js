// ZooKeeper + broker 1 + Kafka UI on ec2-zookeeper and broker 2 on ec2-broker-2, then the topics.
import { hostnameOf } from '../lib/config.js';
import { HOSTS } from '../lib/instances.js';
import { inDir, waitHealthy } from './shell.js';
import { configureNginx } from './tls.js';

export const hosts = [HOSTS.zookeeper, HOSTS.broker2];

export async function envFiles(ctx) {
  const { env } = ctx.config;
  const ips = {
    EC2_ZOOKEEPER_PRIVATE_IP: ctx.instances.get(HOSTS.zookeeper).privateIp,
    EC2_BROKER_2_PRIVATE_IP: ctx.instances.get(HOSTS.broker2).privateIp,
  };
  return [
    {
      host: HOSTS.zookeeper,
      name: 'zookeeper.env',
      dest: 'deploy/zookeeper/.env',
      text: await ctx.renderExample('zookeeper', {
        ...ips,
        KAFKA_UI_USER: env.KAFKA_UI_USER,
        KAFKA_UI_PASSWORD: env.KAFKA_UI_PASSWORD,
      }),
    },
    {
      host: HOSTS.broker2,
      name: 'broker-2.env',
      dest: 'deploy/broker-2/.env',
      text: await ctx.renderExample('broker-2', ips),
    },
  ];
}

export async function deploy(ctx) {
  const zookeeper = ctx.instances.get(HOSTS.zookeeper);
  const broker2 = ctx.instances.get(HOSTS.broker2);
  const log = ctx.logger('kafka');
  const up = ['docker compose pull --quiet --ignore-buildable', 'docker compose up -d --remove-orphans'];

  // Both brokers start in parallel; each one waits for ZooKeeper through its own healthcheck.
  await Promise.all([
    ctx.runRemote(zookeeper, [...inDir('deploy/zookeeper', ...up), ...waitHealthy('et-kafka-broker-1')], {
      label: 'docker compose up (zookeeper + broker 1 + kafka ui)',
      log,
    }),
    ctx.runRemote(broker2, [...inDir('deploy/broker-2', ...up), ...waitHealthy('et-kafka-broker-2')], {
      label: 'docker compose up (broker 2)',
      log,
    }),
  ]);

  await ctx.runRemote(zookeeper, inDir(
    'deploy/zookeeper',
    'docker compose --profile init run --rm kafka-init',
    'docker exec -e KAFKA_OPTS= et-kafka-broker-1 kafka-topics --bootstrap-server localhost:9092 --list',
  ), { label: 'create kafka topics', log });

  await configureNginx(ctx, zookeeper, {
    confPath: 'deploy/zookeeper/nginx/ec2-zookeeper.conf',
    siteName: 'ec2-zookeeper',
    domain: hostnameOf(ctx.config.env.KAFKA_UI_URL),
  });
}
