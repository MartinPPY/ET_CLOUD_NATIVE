// Finds the running EC2 instances by their Name tag (set by terraform/modules/compute).
import { DescribeInstancesCommand } from '@aws-sdk/client-ec2';

export const HOSTS = {
  frontend: 'ec2-frontend',
  zookeeper: 'ec2-zookeeper',
  broker1: 'ec2-broker-1',
  broker2: 'ec2-broker-2',
  monitoring: 'ec2-monitoring',
};

export async function findInstances(ec2, names = Object.values(HOSTS)) {
  const { Reservations = [] } = await ec2.send(new DescribeInstancesCommand({
    Filters: [
      { Name: 'tag:Name', Values: names },
      { Name: 'instance-state-name', Values: ['running'] },
    ],
  }));

  const instances = new Map();
  for (const instance of Reservations.flatMap((reservation) => reservation.Instances ?? [])) {
    const name = instance.Tags?.find((tag) => tag.Key === 'Name')?.Value;
    if (instances.has(name)) {
      throw new Error(`More than one running instance is tagged Name=${name}`);
    }
    instances.set(name, { name, id: instance.InstanceId, privateIp: instance.PrivateIpAddress });
  }

  const missing = names.filter((name) => !instances.has(name));
  if (missing.length > 0) {
    throw new Error(`No running instance found for: ${missing.join(', ')} (run terraform apply first)`);
  }
  return instances;
}
