const fs = require('fs');
const path = require('path');
const { spawn, execFileSync } = require('child_process');
const { isLocalHost } = require('./db');

function findMysqlTransport(host) {
  const candidates = [];
  if (process.platform === 'win32') {
    try {
      const out = execFileSync('where.exe', ['mysql'], { encoding: 'utf8', stdio: ['ignore', 'pipe', 'ignore'] }).trim();
      if (out) candidates.push(out.split(/\r?\n/)[0].trim());
    } catch {
      // not on PATH
    }
    candidates.push(
      'C:\\Program Files\\MySQL\\MySQL Server 8.4\\bin\\mysql.exe',
      'C:\\Program Files\\MySQL\\MySQL Server 8.0\\bin\\mysql.exe'
    );
  } else {
    candidates.push('mysql');
  }

  for (const bin of candidates) {
    if (bin === 'mysql' || fs.existsSync(bin)) {
      return { kind: 'binary', bin };
    }
  }

  if (isLocalHost(host)) {
    try {
      const running = execFileSync('docker', ['ps', '--filter', 'name=sn-mysql', '--format', '{{.Names}}'], {
        encoding: 'utf8',
        stdio: ['ignore', 'pipe', 'ignore']
      }).trim();
      if (running.split(/\r?\n/).includes('sn-mysql')) {
        return { kind: 'docker', container: 'sn-mysql' };
      }
    } catch {
      // docker not running
    }
  }

  throw new Error('Could not find mysql CLI on PATH or in Program Files, and sn-mysql Docker container is not running.');
}

function streamSqlIntoSchema(cfg, schemaName, sqlFilePath, { disableFkChecks = false } = {}) {
  if (!fs.existsSync(sqlFilePath)) {
    throw new Error(`SQL file not found: ${sqlFilePath}`);
  }
  const transport = findMysqlTransport(cfg.host);
  const env = { ...process.env, MYSQL_PWD: cfg.password };

  const args = transport.kind === 'binary'
    ? [
        `--host=${cfg.host === 'localhost' ? '127.0.0.1' : cfg.host}`,
        '--protocol=TCP',
        `--port=${cfg.port}`,
        `--user=${cfg.user}`,
        '--default-character-set=utf8mb4'
      ]
    : ['exec', '-i', '-e', `MYSQL_PWD=${cfg.password}`, transport.container, 'mysql', `--user=${cfg.user}`, '--default-character-set=utf8mb4'];

  const cmd = transport.kind === 'binary' ? transport.bin : 'docker';

  return new Promise((resolve, reject) => {
    const child = spawn(cmd, args, { env, stdio: ['pipe', 'ignore', 'pipe'] });
    let stderr = '';
    child.stderr.on('data', (chunk) => {
      const text = chunk.toString('utf8');
      // Avoid echoing SQL lines or credentials; keep only concise MySQL errors.
      if (stderr.length < 2000) stderr += text;
    });
    child.on('error', reject);
    child.on('close', (code) => {
      if (code === 0) resolve();
      else reject(new Error(`mysql import exited with code ${code}: ${stderr.trim().slice(0, 500)}`));
    });

    const header = [];
    if (disableFkChecks) header.push('SET FOREIGN_KEY_CHECKS=0;');
    if (schemaName) header.push(`USE \`${schemaName}\`;`);
    if (header.length) child.stdin.write(header.join('\n') + '\n');

    const stream = fs.createReadStream(sqlFilePath);
    stream.on('error', (err) => {
      child.kill();
      reject(err);
    });
    stream.on('end', () => {
      if (disableFkChecks) child.stdin.write('\nSET FOREIGN_KEY_CHECKS=1;\n');
      child.stdin.end();
    });
    stream.pipe(child.stdin, { end: false });
  });
}

module.exports = {
  findMysqlTransport,
  streamSqlIntoSchema
};
