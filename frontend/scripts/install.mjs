import { existsSync } from 'node:fs';
import { spawnSync } from 'node:child_process';
const npm = process.platform === 'win32' ? 'npm.cmd' : 'npm';
function run(args) {
  const result = spawnSync(npm, args, {stdio:'inherit', shell:process.platform==='win32'});
  if (result.error) throw result.error;
  if (result.status !== 0) process.exit(result.status ?? 1);
}
if (!existsSync('package-lock.json')) {
  console.warn('Initial dependency resolution: generate and review package-lock.json before qualification.');
  run(['install','--package-lock-only','--ignore-scripts','--no-audit','--no-fund']);
}
run(['ci','--no-audit','--no-fund']);
