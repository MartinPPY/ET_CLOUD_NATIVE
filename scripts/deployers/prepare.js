// Downloads the bundle and the rendered .env files of one host into /opt/et.
import { REMOTE_ROOT, quote } from './shell.js';

export function prepareCommands(bundleUrl, envFiles) {
  return [
    'tmp=$(mktemp -d)',
    'trap \'rm -rf "$tmp"\' EXIT',
    `curl -fsSL --retry 3 -o "$tmp/bundle.tgz" ${quote(bundleUrl)}`,
    `mkdir -p ${REMOTE_ROOT}`,
    // Replace the previous copy; Docker named volumes keep the service data.
    `rm -rf ${REMOTE_ROOT}/deploy ${REMOTE_ROOT}/frontend`,
    `tar -xzf "$tmp/bundle.tgz" -C ${REMOTE_ROOT} --no-same-owner`,
    // Bundles built on Windows may carry CRLF line endings and lose the executable bit.
    `find ${REMOTE_ROOT}/deploy ${REMOTE_ROOT}/frontend/docker -type f \\( -name '*.sh' -o -name '*.py' -o -name '*.yml' -o -name '*.yaml' -o -name '*.conf' -o -name '*.alloy' \\) -exec sed -i 's/\\r$//' {} +`,
    `find ${REMOTE_ROOT} -type f -name '*.sh' -exec chmod +x {} +`,
    ...envFiles.flatMap(({ url, dest }) => [
      `curl -fsSL --retry 3 -o ${REMOTE_ROOT}/${dest} ${quote(url)}`,
      `chmod 600 ${REMOTE_ROOT}/${dest}`,
    ]),
    `echo "bundle extracted in ${REMOTE_ROOT} with ${envFiles.length} .env file(s)"`,
  ];
}

export async function prepareHost(ctx, instance, envFiles) {
  const log = ctx.logger(instance.name);
  await ctx.runRemote(instance, prepareCommands(ctx.bundleUrl, envFiles), { label: 'prepare host', log });
}
