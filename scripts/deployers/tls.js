// Installs the host Nginx site of a service (always) and its TLS certificate with Certbot.
// - With --tls: issues (or keeps) the certificate; the DNS A record must point to the instance Elastic IP.
// - Without --tls: if a certificate already exists for the domain, it is reinstalled, because copying the
//   versioned .conf again would otherwise drop the HTTPS server block added by Certbot.
import { REMOTE_ROOT, quote } from './shell.js';

export function nginxCommands({ confPath, siteName, domain, email, issueCertificate }) {
  const site = `/etc/nginx/sites-available/${siteName}.conf`;
  const commands = [
    `cp ${REMOTE_ROOT}/${confPath} ${site}`,
    `sed -i -E ${quote(`s/^(\\s*server_name)\\s+[^;]+;/\\1 ${domain};/`)} ${site}`,
    `ln -sf ${site} /etc/nginx/sites-enabled/${siteName}.conf`,
    'rm -f /etc/nginx/sites-enabled/default',
    'nginx -t',
    'systemctl reload nginx',
  ];

  if (issueCertificate) {
    commands.push(
      `certbot --nginx -d ${quote(domain)} --redirect --non-interactive --agree-tos --keep-until-expiring -m ${quote(email)}`,
    );
  } else {
    commands.push(
      `if [ -d /etc/letsencrypt/live/${domain} ]; then`,
      `  certbot install --nginx --cert-name ${quote(domain)} --redirect --non-interactive`,
      'else',
      `  echo "no certificate for ${domain}: serving HTTP only (run with --tls to issue one)"`,
      'fi',
    );
  }

  return [...commands, 'nginx -t', 'systemctl reload nginx', `curl -s -m 5 -o /dev/null -w "nginx ${domain}: %{http_code}\\n" -H "Host: ${domain}" http://127.0.0.1/`];
}

export async function configureNginx(ctx, instance, { confPath, siteName, domain }) {
  const log = ctx.logger(instance.name);
  const issueCertificate = ctx.config.tls;
  await ctx.runRemote(
    instance,
    nginxCommands({ confPath, siteName, domain, email: ctx.config.env.CERTBOT_EMAIL, issueCertificate }),
    { label: `nginx${issueCertificate ? ' + certbot' : ''} (${domain})`, log },
  );
}
