// Loads scripts/.env, parses the CLI flags and validates the variables required by the selected targets.
import { existsSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { parseArgs } from 'node:util';

export const SCRIPTS_DIR = fileURLToPath(new URL('..', import.meta.url));
export const REPO_ROOT = fileURLToPath(new URL('../..', import.meta.url));

export const TARGETS = ['monitoring', 'kafka', 'frontend', 'agent'];

const REQUIRED = {
  common: ['AWS_REGION', 'S3_BUCKET'],
  monitoring: ['GRAFANA_ROOT_URL', 'GRAFANA_ADMIN_USER', 'GRAFANA_ADMIN_PASSWORD'],
  kafka: ['KAFKA_UI_URL', 'KAFKA_UI_USER', 'KAFKA_UI_PASSWORD'],
  frontend: ['FRONTEND_URL', 'VITE_ENTRA_CLIENT_ID', 'VITE_ENTRA_TENANT_ID', 'VITE_API_SCOPES', 'VITE_API_BASE_URL'],
  agent: [],
};

// The public URLs are always required (they name the Nginx sites); TLS (the default) adds the Certbot email.
const REQUIRED_WITH_TLS = ['CERTBOT_EMAIL'];

const HELP = `Usage: node main.js [--only=monitoring,kafka,frontend,agent] [--no-tls] [--no-generator] [--dry-run]

  --only          Comma separated targets to deploy (default: all)
  --no-tls        Skip Certbot (default: issue or keep the Let's Encrypt certificates; Nginx sites are always configured)
  --no-generator  kafka target: stop the test sales generator instead of leaving it running on ec2-broker-1
  --dry-run       Validate config, find the instances and build the bundle without uploading or running anything
  --help          Show this message`;

// `npm run deploy --tls` (without `--`) makes npm keep the flags as its own config (npm_config_tls, ...)
// and run the script without them. npm 11 exports --tls as "true" and --no-tls as "" (empty); --only is an
// npm config of its own and is not exported at all, so it cannot be detected here (documented in README).
const SWALLOWED_FLAGS = {
  tls: 'npm_config_tls',
  generator: 'npm_config_generator',
  only: 'npm_config_only',
  'dry-run': 'npm_config_dry_run',
};

export function assertNoSwallowedFlags(env) {
  if (!env.npm_lifecycle_event) return;
  const swallowed = Object.entries(SWALLOWED_FLAGS)
    .filter(([, variable]) => env[variable] !== undefined)
    .map(([flag, variable]) => (['', 'false'].includes(env[variable]) ? `--no-${flag}` : `--${flag}`));
  if (swallowed.length > 0) {
    throw new Error(
      `npm consumed ${swallowed.join(', ')} instead of passing them to the script. ` +
      `Put them after "--", e.g.: npm run ${env.npm_lifecycle_event} -- ${swallowed.join(' ')}`,
    );
  }
}

export function parseCliArgs(argv) {
  const { values } = parseArgs({
    args: argv,
    options: {
      only: { type: 'string' },
      // TLS is on by default so a plain `npm run deploy` issues the certificates; --no-tls turns it off.
      tls: { type: 'boolean', default: true },
      // The kafka target leaves the test sales generator running; --no-generator stops it instead.
      generator: { type: 'boolean', default: true },
      'dry-run': { type: 'boolean', default: false },
      help: { type: 'boolean', default: false },
    },
    strict: true,
    allowNegative: true,
  });

  const only = values.only
    ? values.only.split(',').map((target) => target.trim()).filter(Boolean)
    : [...TARGETS];
  const unknown = only.filter((target) => !TARGETS.includes(target));
  if (unknown.length > 0) {
    throw new Error(`Unknown target(s): ${unknown.join(', ')}. Valid targets: ${TARGETS.join(', ')}`);
  }

  return {
    targets: new Set(only),
    tls: values.tls,
    generator: values.generator,
    dryRun: values['dry-run'],
    help: values.help,
  };
}

const isMissing = (value) => value === undefined || value.trim() === '' || /^<.+>$/.test(value.trim());

export function buildConfig(env, options) {
  const groups = [REQUIRED.common, ...[...options.targets].map((target) => REQUIRED[target])];
  if (options.tls) {
    groups.push(REQUIRED_WITH_TLS);
  }

  const required = [...new Set(groups.flat())];
  const missing = required.filter((name) => isMissing(env[name]));
  if (missing.length > 0) {
    throw new Error(`Missing or placeholder values in scripts/.env: ${missing.join(', ')}`);
  }

  return {
    ...options,
    env: Object.fromEntries(required.map((name) => [name, env[name].trim()])),
  };
}

export function loadConfig(argv = process.argv.slice(2), envPath = `${SCRIPTS_DIR}.env`) {
  assertNoSwallowedFlags(process.env);
  const options = parseCliArgs(argv);
  if (options.help) {
    return { ...options, usage: HELP };
  }
  if (existsSync(envPath)) {
    process.loadEnvFile(envPath);
  }
  return buildConfig(process.env, options);
}

export const hostnameOf = (url) => new URL(url).hostname;
