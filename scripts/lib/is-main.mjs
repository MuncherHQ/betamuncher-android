/**
 * True when the module at `importMetaUrl` is the script node was started with.
 *
 * The production-access scripts (start-tunnels, prod-read, dev-prod-readonly,
 * use-readonly-env) are both CLIs and libraries: prod-read imports
 * start-tunnels' forward helpers, and the `node --test` suites import the pure
 * functions. Their CLI body must therefore run only when invoked directly,
 * never on import, or a test run would open SSM sessions.
 *
 * Windows compares case-insensitively: `process.argv[1]` keeps whatever drive
 * letter case the shell passed (`c:\` from Git Bash, `C:\` from cmd), while
 * `import.meta.url` is normalised.
 *
 * Node resolves symlinks in the entry path before loading it, so
 * `import.meta.url` is the real path while `process.argv[1]` keeps the link.
 * When the plain paths differ, compare real paths too.
 */

import { realpathSync } from 'node:fs';
import { resolve } from 'node:path';
import { fileURLToPath } from 'node:url';

const samePath = (a, b) =>
  process.platform === 'win32' ? a.toLowerCase() === b.toLowerCase() : a === b;

const realPath = path => {
  try {
    return realpathSync(path);
  } catch {
    return null;
  }
};

export const isMainModule = importMetaUrl => {
  if (!process.argv[1]) return false;
  const invoked = resolve(process.argv[1]);
  const self = fileURLToPath(importMetaUrl);
  if (samePath(invoked, self)) return true;
  const realInvoked = realPath(invoked);
  const realSelf = realPath(self);
  return Boolean(realInvoked && realSelf && samePath(realInvoked, realSelf));
};
