import assert from 'node:assert/strict';
import { describe, it } from 'node:test';
import { renderEnv } from '../lib/env-file.js';

describe('renderEnv', () => {
  it('replaces only the given keys and keeps comments and defaults', () => {
    const template = '# comment\r\nVERSION=1.0\r\nIP=<IP>\r\n\r\n';
    assert.equal(renderEnv(template, { IP: '10.0.0.5' }), '# comment\nVERSION=1.0\nIP=10.0.0.5\n');
  });

  it('appends keys that are not in the template', () => {
    assert.equal(renderEnv('A=1\n', { B: '2' }), 'A=1\nB=2\n');
  });

  it('fails when a placeholder is left unresolved', () => {
    assert.throws(() => renderEnv('IP=<IP>\nPASSWORD=<PASSWORD>\n', { IP: '10.0.0.5' }), /PASSWORD/);
  });

  it('does not leak secret values in the error message', () => {
    assert.throws(
      () => renderEnv('SECRET=x\nOTHER=<OTHER>\n', { SECRET: 's3cr3t' }),
      (error) => !error.message.includes('s3cr3t'),
    );
  });
});
