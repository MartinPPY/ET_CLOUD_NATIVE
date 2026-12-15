// React SPA on ec2-frontend (deploy/frontend), built on the host from the bundled frontend/ sources.
import { hostnameOf } from '../lib/config.js';
import { HOSTS } from '../lib/instances.js';
import { inDir } from './shell.js';
import { configureNginx } from './tls.js';

export const hosts = [HOSTS.frontend];

export async function envFiles(ctx) {
  const { env } = ctx.config;
  return [{
    host: HOSTS.frontend,
    name: 'frontend.env',
    dest: 'deploy/frontend/.env',
    text: await ctx.renderExample('frontend', {
      FRONTEND_URL: env.FRONTEND_URL.replace(/\/+$/, ''),
      VITE_ENTRA_CLIENT_ID: env.VITE_ENTRA_CLIENT_ID,
      VITE_ENTRA_TENANT_ID: env.VITE_ENTRA_TENANT_ID,
      VITE_API_SCOPES: env.VITE_API_SCOPES,
      VITE_API_BASE_URL: env.VITE_API_BASE_URL,
    }),
  }];
}

export async function deploy(ctx) {
  const instance = ctx.instances.get(HOSTS.frontend);
  const log = ctx.logger('frontend');

  await ctx.runRemote(instance, [
    ...inDir('deploy/frontend', 'docker compose up -d --build --remove-orphans'),
    'for _ in $(seq 1 30); do curl -fsS http://127.0.0.1:8080/healthz && break; sleep 2; done',
    'curl -fsS http://127.0.0.1:8080/healthz',
    'docker image prune -f',
  ], { label: 'docker compose up --build (frontend)', log, timeoutSeconds: 1800 });

  await configureNginx(ctx, instance, {
    confPath: 'deploy/frontend/nginx/et-frontend.conf',
    siteName: 'et-frontend',
    domain: hostnameOf(ctx.config.env.FRONTEND_URL),
  });
}
