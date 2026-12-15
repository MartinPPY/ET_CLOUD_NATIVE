// Shell snippets shared by the deployers. Every script runs as root through SSM (AWS-RunShellScript).

export const REMOTE_ROOT = '/opt/et';

export const quote = (value) => `'${String(value).replace(/'/g, `'\\''`)}'`;

export const inDir = (relativeDir, ...commands) => [`cd ${REMOTE_ROOT}/${relativeDir}`, ...commands];

// Waits until an HTTP endpoint of the host answers 2xx (for images without a shell, such as Loki).
export const waitHttp = (url, name, timeoutSeconds = 300) => [
  `for _ in $(seq 1 ${Math.ceil(timeoutSeconds / 5)}); do curl -fsS -m 5 -o /dev/null ${url} && break; sleep 5; done`,
  `curl -fsS -m 5 -o /dev/null ${url} || { echo "${name} is not ready at ${url}" >&2; exit 1; }`,
  `echo "${name} is ready"`,
];

// Waits until a container reports a healthy status (requires a healthcheck in the compose file).
export const waitHealthy = (container, timeoutSeconds = 600) => [
  `for _ in $(seq 1 ${Math.ceil(timeoutSeconds / 5)}); do`,
  `  status=$(docker inspect -f '{{.State.Health.Status}}' ${container} 2>/dev/null || echo missing)`,
  `  [ "$status" = healthy ] && break`,
  '  sleep 5',
  'done',
  `[ "$status" = healthy ] || { echo "${container} is $status" >&2; docker logs --tail 50 ${container} >&2 || true; exit 1; }`,
  `echo "${container} is healthy"`,
];
