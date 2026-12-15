// Minimal logger with a per-service prefix. Never pass secret values to it.

const time = () => new Date().toISOString().slice(11, 19);

export function createLogger(scope) {
  const prefix = (level) => `${time()} ${level} [${scope}]`;
  return {
    info: (message) => console.log(`${prefix('INFO ')} ${message}`),
    warn: (message) => console.warn(`${prefix('WARN ')} ${message}`),
    error: (message) => console.error(`${prefix('ERROR')} ${message}`),
    block: (title, text) => {
      if (!text?.trim()) return;
      console.log(`${prefix('INFO ')} ${title}\n${text.trimEnd().replace(/^/gm, '    ')}`);
    },
  };
}
