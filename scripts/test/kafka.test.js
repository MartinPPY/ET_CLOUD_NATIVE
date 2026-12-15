import assert from 'node:assert/strict';
import { describe, it } from 'node:test';
import { GENERATOR, generatorCommands } from '../deployers/kafka.js';
import { HOSTS } from '../lib/instances.js';

describe('generatorCommands', () => {
  it('runs a single generator on ec2-broker-1', () => {
    assert.equal(GENERATOR.host, HOSTS.broker1);
    assert.equal(GENERATOR.script, '/opt/et/deploy/broker/generate-sales.py');
  });

  it('stops any previous copy before starting it as a systemd unit', () => {
    const script = generatorCommands(true).join('\n');
    const stopAt = script.indexOf(`systemctl stop ${GENERATOR.unit}`);
    const pkillAt = script.indexOf('pkill -f');
    const startAt = script.indexOf(`systemd-run --unit=${GENERATOR.unit}`);
    assert.ok(stopAt >= 0 && pkillAt >= 0 && startAt >= 0);
    assert.ok(stopAt < startAt && pkillAt < startAt);
    assert.match(script, /Restart=on-failure/);
    assert.match(script, new RegExp(`python3 ${GENERATOR.script}`));
    assert.match(script, new RegExp(`systemctl is-active --quiet ${GENERATOR.unit}`));
  });

  it('only stops the generator with --no-generator', () => {
    const script = generatorCommands(false).join('\n');
    assert.match(script, new RegExp(`systemctl stop ${GENERATOR.unit}`));
    assert.doesNotMatch(script, /systemd-run/);
  });
});
