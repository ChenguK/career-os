import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { spawn } from 'node:child_process';

// Never evaluate shell syntax or return/log file contents. Only server-side intelligence settings.
export function localBackendEnvironment(content, external = process.env) {
  const values = {};
  for (const line of content.split(/\r?\n/)) {
    if (!line.trim() || line.trim().startsWith('#')) continue;
    const match = line.match(/^\s*(?:export\s+)?(CAREEROS_INTELLIGENCE_[A-Z0-9_]+)\s*=\s*(.*?)\s*$/);
    if (!match) continue;
    let value = match[2];
    if (/^(['"]).*\1$/.test(value)) value = value.slice(1, -1);
    else value = value.replace(/\s+#.*$/, '');
    if (/[\r\n\0]/.test(value)) throw new Error('Invalid local intelligence configuration');
    values[match[1]] = value;
  }
  return {...values, ...external};
}
if (process.argv[1] && path.resolve(process.argv[1]) === fileURLToPath(import.meta.url)) {
  const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..');
  const local = path.join(root, '.env.local');
  const content = fs.existsSync(local) ? fs.readFileSync(local, 'utf8') : '';
  const env = localBackendEnvironment(content);
  env.JAVA_HOME ??= '/Library/Java/JavaVirtualMachines/temurin-21.jdk/Contents/Home';
  env.CAREEROS_WORKER_NODE ??= process.execPath;
  const child = spawn(path.join(root, 'backend', 'mvnw'), ['spring-boot:run', '-Dspring-boot.run.jvmArguments=-Dspring.devtools.restart.enabled=false'], {cwd:path.join(root,'backend'), env, stdio:'inherit'});
  for (const signal of ['SIGINT','SIGTERM']) process.on(signal,()=>child.kill(signal));
  child.on('error',()=>{console.error('CareerOS backend could not start. Check Java and Maven setup.');process.exitCode=1;});
  child.on('exit',code=>{process.exitCode=code??1;});
}
