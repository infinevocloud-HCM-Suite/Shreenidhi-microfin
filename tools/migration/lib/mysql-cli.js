const fs = require('fs');
const path = require('path');
const { spawn, execFileSync } = require('child_process');
const { isLocalHost, StepError } = require('./db');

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

  throw new StepError('Could not find mysql CLI on PATH or in Program Files, and sn-mysql Docker container is not running.');
}

function streamSqlIntoSchema(cfg, schemaName, sqlFilePath, { disableFkChecks = false } = {}) {
  if (!fs.existsSync(sqlFilePath)) {
    throw new StepError(`SQL file not found: ${sqlFilePath}`);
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
    : // TCP inside the container, not the socket: the migration user is created REQUIRE SSL, and only a
      // TCP connection is encrypted. MYSQL_PWD is passed by name, so the password is not on a command line.
      ['exec', '-i', '-e', 'MYSQL_PWD', transport.container, 'mysql', '--protocol=TCP', '--host=127.0.0.1', `--user=${cfg.user}`, '--default-character-set=utf8mb4'];

  const cmd = transport.kind === 'binary' ? transport.bin : 'docker';

  return new Promise((resolve, reject) => {
    const child = spawn(cmd, args, { env, stdio: ['pipe', 'ignore', 'pipe'] });
    let stderr = '';
    child.stderr.on('data', (chunk) => {
      const text = chunk.toString('utf8');
      if (stderr.length < 2000) stderr += text;
    });
    child.on('error', (err) => reject(new StepError(`mysql client could not be started (${err.code || 'UNKNOWN'})`)));
    child.on('close', (code) => {
      if (code === 0) resolve();
      else {
        // mysql's message can quote row values; keep only "ERROR <code> (<state>) at line <n>" (T-45 rule 3).
        const codes = (stderr.match(/ERROR \d+ \(\w+\)(?: at line \d+)?/g) || []).slice(0, 3).join('; ');
        reject(new StepError(`mysql import exited with code ${code}${codes ? `: ${codes}` : ''}`));
      }
    });

    const header = [];
    if (disableFkChecks) header.push('SET FOREIGN_KEY_CHECKS=0;');
    if (schemaName) header.push(`USE \`${schemaName}\`;`);
    if (header.length) child.stdin.write(header.join('\n') + '\n');

    const stream = fs.createReadStream(sqlFilePath);
    stream.on('error', (err) => {
      child.kill();
      reject(new StepError(`SQL file could not be read (${err.code || 'UNKNOWN'})`));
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
