// Runs shell commands on an instance through SSM Run Command and waits for the result.
import { setTimeout as sleep } from 'node:timers/promises';
import { GetCommandInvocationCommand, SendCommandCommand } from '@aws-sdk/client-ssm';

const POLL_MS = 5000;
const PENDING = new Set(['Pending', 'InProgress', 'Delayed']);
const OUTPUT_TAIL = 40;

const tail = (text = '', lines = OUTPUT_TAIL) => text.trimEnd().split('\n').slice(-lines).join('\n');

export function createRemote(ssm, { dryRun = false } = {}) {
  return async function runRemote(instance, commands, { label, log, timeoutSeconds = 900 }) {
    if (dryRun) {
      log.info(`[dry-run] ${label} on ${instance.name} (${commands.length} command lines)`);
      return '';
    }

    log.info(`${label} on ${instance.name}...`);
    // AWS-RunShellScript uses /bin/sh (dash on Debian), so the script is shipped as base64 and run with bash.
    const script = ['set -euo pipefail', ...commands].join('\n');
    const encoded = Buffer.from(script, 'utf8').toString('base64');
    const { Command } = await ssm.send(new SendCommandCommand({
      DocumentName: 'AWS-RunShellScript',
      InstanceIds: [instance.id],
      Comment: `et deploy: ${label}`.slice(0, 100),
      TimeoutSeconds: timeoutSeconds,
      Parameters: {
        commands: [`echo '${encoded}' | base64 -d > /tmp/et-deploy.$$.sh`, `bash /tmp/et-deploy.$$.sh; rc=$?; rm -f /tmp/et-deploy.$$.sh; exit $rc`],
        executionTimeout: [String(timeoutSeconds)],
      },
    }));

    const deadline = Date.now() + (timeoutSeconds + 120) * 1000;
    while (Date.now() < deadline) {
      await sleep(POLL_MS);
      let invocation;
      try {
        invocation = await ssm.send(new GetCommandInvocationCommand({ CommandId: Command.CommandId, InstanceId: instance.id }));
      } catch (error) {
        if (error.name === 'InvocationDoesNotExist') continue;
        throw error;
      }
      if (PENDING.has(invocation.Status)) continue;

      if (invocation.Status === 'Success') {
        log.block(`${label} output (last ${OUTPUT_TAIL} lines):`, tail(invocation.StandardOutputContent));
        return invocation.StandardOutputContent ?? '';
      }
      log.block(`${label} stdout:`, tail(invocation.StandardOutputContent));
      log.block(`${label} stderr:`, tail(invocation.StandardErrorContent));
      throw new Error(`${label} on ${instance.name} ended with ${invocation.Status} (command ${Command.CommandId})`);
    }
    throw new Error(`${label} on ${instance.name} timed out (command ${Command.CommandId})`);
  };
}
