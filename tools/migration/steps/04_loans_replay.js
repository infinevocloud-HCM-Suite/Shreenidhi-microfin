const path = require('node:path');
const crypto = require('node:crypto');
const { spawn } = require('node:child_process');
const { REPO_ROOT, startRun, finishRun } = require('../lib/db');
const { findMissingPartBTables } = require('./02_preflight');

function runMvnStreaming(mvnCmd, mvnArgs, cwd, env) {
  return new Promise((resolve, reject) => {
    const child = spawn(mvnCmd, mvnArgs, { cwd, env, stdio: ['ignore', 'pipe', 'pipe'] });
    const captured = [];
    const pushLine = (line) => {
      const trimmed = line.trim();
      if (!trimmed) return;
      captured.push(trimmed);
      if (captured.length > 80) captured.shift();
      if (/T-13 (progress:|quarantined|business loan migration finished)/i.test(trimmed)) {
        console.log(`  [java] ${trimmed}`);
      }
    };
    let outBuf = '';
    let errBuf = '';
    child.stdout.on('data', (chunk) => {
      outBuf += chunk.toString('utf8');
      const parts = outBuf.split(/\r?\n/);
      outBuf = parts.pop() || '';
      parts.forEach(pushLine);
    });
    child.stderr.on('data', (chunk) => {
      errBuf += chunk.toString('utf8');
      const parts = errBuf.split(/\r?\n/);
      errBuf = parts.pop() || '';
      parts.forEach(pushLine);
    });
    child.on('error', reject);
    child.on('close', (code) => {
      if (outBuf) pushLine(outBuf);
      if (errBuf) pushLine(errBuf);
      if (code === 0) resolve();
      else {
        const interesting = captured.filter((l) => /ERROR|Caused by:|Exception|BusinessLoanMigration/i.test(l)).slice(0, 12);
        const tail = captured.slice(-25);
        reject(new Error(`mvn exited with code ${code} :: ${[...interesting, ...tail].join(' | ')}`));
      }
    });
  });
}

async function run({ pool, cfg, opts }) {
  if (opts.mode === 'trial') {
    const runId = await startRun(pool, '04-loans-replay', opts.mode);
    const counts = {
      message: 'SKIPPED — trial mode runs masters only; pass --mode full for T-13 business loan replay'
    };
    await finishRun(pool, runId, 'SUCCESS', counts);
    return { runId, status: 'SKIPPED', counts };
  }

  // Verify Part B target tables (T-34 / T-54) exist before invoking the Java runner
  const missingPartBTables = await findMissingPartBTables(pool);
  if (missingPartBTables.length > 0) {
    throw new Error(`04-loans-replay requires T-34 / T-54 target tables; missing: ${missingPartBTables.join(', ')}`);
  }

  // Verify prerequisite T-45 Part A master mappings exist
  const [prereqRows] = await pool.query(
    `SELECT SUM(entity_kind = 'BRANCH') AS branches,
            SUM(entity_kind = 'CUSTOMER') AS customers
       FROM sn_legacy.migration_id_map`
  );
  const branches = Number(prereqRows[0]?.branches || 0);
  if (branches === 0) {
    throw new Error('04-loans-replay requires 03-masters to populate BRANCH mappings in sn_legacy.migration_id_map first.');
  }

  const backendDir = path.join(REPO_ROOT, 'backend');
  const childEnv = {
    ...process.env,
    DB_HOST: cfg.host,
    DB_PORT: String(cfg.port),
    DB_USER: cfg.user,
    DB_PASSWORD: cfg.password,
    FLYWAY_USER: cfg.user,
    FLYWAY_PASSWORD: cfg.password,
    APP_JWT_SECRET: process.env.APP_JWT_SECRET || crypto.randomBytes(48).toString('base64'),
    FILE_STORE_SIGNING_KEY: process.env.FILE_STORE_SIGNING_KEY || crypto.randomBytes(24).toString('hex')
  };

  const mvnCmd = process.platform === 'win32' ? 'cmd.exe' : './mvnw';
  const mvnArgs = process.platform === 'win32'
    ? ['/c', 'mvn.cmd', '-o', '-q', 'spring-boot:run', '-Dspring-boot.run.profiles=migration']
    : ['-o', '-q', 'spring-boot:run', '-Dspring-boot.run.profiles=migration'];

  await runMvnStreaming(mvnCmd, mvnArgs, backendDir, childEnv);

  const [runRows] = await pool.query(
    `SELECT id, status, counts_json, error_summary
       FROM sn_legacy.migration_run
      WHERE step_name = '04-loans-replay'
      ORDER BY id DESC
      LIMIT 1`
  );
  if (!runRows.length) {
    throw new Error('Java BusinessLoanMigrationRunner finished without recording a migration_run row.');
  }
  const latest = runRows[0];
  if (latest.status !== 'SUCCESS') {
    throw new Error(`04-loans-replay Java runner ended with status ${latest.status}: ${latest.error_summary || ''}`);
  }
  const counts = typeof latest.counts_json === 'string' ? JSON.parse(latest.counts_json) : (latest.counts_json || {});
  return { runId: Number(latest.id), status: 'PASS', counts };
}

module.exports = { run };
