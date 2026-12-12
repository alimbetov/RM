import { existsSync } from 'node:fs';
import { spawnSync } from 'node:child_process';
const npm = process.platform === 'win32' ? 'npm.cmd' : 'npm';
function run(args) {
  const result = spawnSync(npm, args, {stdio:'inherit', shell:process.platform==='win32'});
  if (result.error) throw result.error;
  if (result.status !== 0) process.exit(result.status ?? 1);
}
if (!existsSync('package-lock.json')) throw new Error('Canonical frontend package-lock.json required');
run(['ci','--no-audit','--no-fund']);
