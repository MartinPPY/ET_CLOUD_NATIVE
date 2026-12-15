import assert from 'node:assert/strict';
import { describe, it } from 'node:test';
import { assertNoSwallowedFlags, buildConfig, parseCliArgs, TARGETS } from '../lib/config.js';

const baseEnv = { AWS_REGION: 'us-east-1', S3_BUCKET: 'actividad-devops' };

describe('parseCliArgs', () => {
  it('selects every target by default', () => {
    const options = parseCliArgs([]);
    assert.deepEqual([...options.targets], TARGETS);
    assert.equal(options.tls, true);
    assert.equal(options.generator, true);
    assert.equal(options.dryRun, false);
  });

  it('parses --no-generator', () => {
    assert.equal(parseCliArgs(['--no-generator']).generator, false);
  });

  it('parses --only, --no-tls and --dry-run', () => {
    const options = parseCliArgs(['--only=kafka, agent', '--no-tls', '--dry-run']);
    assert.deepEqual([...options.targets], ['kafka', 'agent']);
    assert.equal(options.tls, false);
    assert.equal(options.dryRun, true);
  });

  it('rejects unknown targets', () => {
    assert.throws(() => parseCliArgs(['--only=database']), /database/);
  });
});

describe('buildConfig', () => {
  it('requires only the variables of the selected targets', () => {
    const config = buildConfig(baseEnv, parseCliArgs(['--only=agent', '--no-tls']));
    assert.deepEqual(Object.keys(config.env).sort(), ['AWS_REGION', 'S3_BUCKET']);
  });

  it('treats empty and <placeholder> values as missing', () => {
    const env = { ...baseEnv, KAFKA_UI_USER: 'admin', KAFKA_UI_PASSWORD: '<KAFKA_UI_PASSWORD>' };
    assert.throws(() => buildConfig(env, parseCliArgs(['--only=kafka', '--no-tls'])), /KAFKA_UI_PASSWORD/);
  });

  it('requires the public URL of the Nginx site even with --no-tls', () => {
    const env = { ...baseEnv, KAFKA_UI_USER: 'admin', KAFKA_UI_PASSWORD: 'pw' };
    assert.throws(() => buildConfig(env, parseCliArgs(['--only=kafka', '--no-tls'])), /KAFKA_UI_URL/);
  });

  it('requires CERTBOT_EMAIL by default and not with --no-tls', () => {
    const env = { ...baseEnv, KAFKA_UI_URL: 'https://kafka.example.cl', KAFKA_UI_USER: 'admin', KAFKA_UI_PASSWORD: 'pw' };
    assert.throws(() => buildConfig(env, parseCliArgs(['--only=kafka'])), /CERTBOT_EMAIL/);
    assert.doesNotThrow(() => buildConfig(env, parseCliArgs(['--only=kafka', '--no-tls'])));
  });

  it('never includes secret values in the error message', () => {
    const env = { ...baseEnv, GRAFANA_ADMIN_PASSWORD: 's3cr3t' };
    assert.throws(
      () => buildConfig(env, parseCliArgs(['--only=monitoring', '--no-tls'])),
      (error) => !error.message.includes('s3cr3t'),
    );
  });
});

describe('assertNoSwallowedFlags', () => {
  it('fails when npm kept --no-tls or --only as its own config', () => {
    const env = { npm_lifecycle_event: 'deploy', npm_config_tls: '', npm_config_only: 'frontend' };
    assert.throws(() => assertNoSwallowedFlags(env), /--no-tls, --only.*npm run deploy -- --no-tls --only/);
  });

  it('accepts flags passed after "--" and direct node runs', () => {
    assert.doesNotThrow(() => assertNoSwallowedFlags({ npm_lifecycle_event: 'deploy' }));
    assert.doesNotThrow(() => assertNoSwallowedFlags({ npm_config_tls: 'true' }));
  });
});
