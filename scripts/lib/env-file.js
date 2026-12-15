// Renders a .env file from a .env.example template, replacing only the given keys.
// Keys that are not in the template are appended at the end.

const LINE = /^(\s*)([A-Za-z_][A-Za-z0-9_]*)=.*$/;

export function renderEnv(template, overrides) {
  const pending = new Map(Object.entries(overrides));
  const lines = template.replace(/\r\n/g, '\n').split('\n').map((line) => {
    const match = LINE.exec(line);
    if (!match || !pending.has(match[2])) {
      return line;
    }
    const value = pending.get(match[2]);
    pending.delete(match[2]);
    return `${match[2]}=${value}`;
  });

  while (lines.length > 0 && lines.at(-1) === '') {
    lines.pop();
  }
  for (const [key, value] of pending) {
    lines.push(`${key}=${value}`);
  }

  const unresolved = lines.filter((line) => LINE.test(line) && /=<[^>]+>/.test(line));
  if (unresolved.length > 0) {
    const keys = unresolved.map((line) => line.split('=')[0]);
    throw new Error(`Unresolved placeholders in rendered .env: ${keys.join(', ')}`);
  }

  return `${lines.join('\n')}\n`;
}
