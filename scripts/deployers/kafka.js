// ZooKeeper + Kafka UI on ec2-zookeeper (public subnet) and one broker on each of ec2-broker-1 and
// ec2-broker-2 (private subnets, one per AZ), then the topics and the test sales generator on ec2-broker-1.
import { hostnameOf } from '../lib/config.js';
import { HOSTS } from '../lib/instances.js';
import { inDir, REMOTE_ROOT, waitHealthy } from './shell.js';
import { configureNginx } from './tls.js';

// Broker id of each broker host (KAFKA_BROKER_ID in deploy/broker/.env).
export const BROKERS = [
  { host: HOSTS.broker1, id: 1 },
  { host: HOSTS.broker2, id: 2 },
];

// Test sales generator (deploy/broker/generate-sales.py): one instance on ec2-broker-1 is enough.
export const GENERATOR = {
  host: HOSTS.broker1,
  unit: 'et-sales-generator',
  script: `${REMOTE_ROOT}/deploy/broker/generate-sales.py`,
};

// Runs the generator as a transient systemd service: it outlives the SSM command, restarts if it fails and
// logs to journald. Any previous copy (including a manual nohup run) is stopped first, so redeploying never
// leaves two generators publishing. With enabled=false it is only stopped.
export function generatorCommands(enabled) {
  const { unit, script } = GENERATOR;
  const stop = [
    `systemctl stop ${unit} 2>/dev/null || true`,
    `systemctl reset-failed ${unit} 2>/dev/null || true`,
    `pkill -f '[g]enerate-sales.py' || true`,
  ];
  if (!enabled) {
    return [...stop, `echo "${unit} stopped (--no-generator)"`];
  }
  return [
    ...stop,
    'command -v python3 >/dev/null || { echo "python3 is not installed" >&2; exit 1; }',
    `systemd-run --unit=${unit} --description='ET test sales generator (ventas-raw)' --collect ` +
      `--property=Restart=on-failure --property=RestartSec=10s --setenv=PYTHONUNBUFFERED=1 python3 ${script}`,
    'sleep 10',
    `systemctl is-active --quiet ${unit} || { journalctl -u ${unit} --no-pager -n 30 >&2; exit 1; }`,
    `journalctl -u ${unit} --no-pager -n 5`,
    `echo "${unit} is running: journalctl -u ${unit} -f to follow it, systemctl stop ${unit} to stop it"`,
  ];
}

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

  // The generator publishes to ventas-raw, so it starts once the topics exist.
  const { generator } = ctx.config;
  await ctx.runRemote(ctx.instances.get(GENERATOR.host), generatorCommands(generator), {
    label: generator ? `start sales generator (${GENERATOR.host})` : `stop sales generator (${GENERATOR.host})`,
    log,
  });

  await configureNginx(ctx, zookeeper, {
    confPath: 'deploy/zookeeper/nginx/ec2-zookeeper.conf',
    siteName: 'ec2-zookeeper',
    domain: hostnameOf(ctx.config.env.KAFKA_UI_URL),
  });
}
