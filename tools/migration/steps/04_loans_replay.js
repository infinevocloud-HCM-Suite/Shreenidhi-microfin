const fs = require('node:fs');
const path = require('node:path');
const crypto = require('node:crypto');
const { spawn } = require('node:child_process');
const { REPO_ROOT, StepError, startRun, finishRun } = require('../lib/db');
const { findMissingPartBTables } = require('./02_preflight');

function findPackagedJar(backendDir) {
  const targetDir = path.join(backendDir, 'target');
  if (!fs.existsSync(targetDir)) return null;
  const jars = fs.readdirSync(targetDir)
    .filter((f) => /^microfin-.*\.jar$/.test(f) && !f.startsWith('original-'))
    .sort();
  return jars.length ? path.join(targetDir, jars[jars.length - 1]) : null;
}

function runJavaStreaming(cmd, args, cwd, env) {
  return new Promise((resolve, reject) => {
    const child = spawn(cmd, args, { cwd, env, stdio: ['ignore', 'pipe', 'pipe'] });
    const pushLine = (line) => {
      const trimmed = line.trim();
      if (!trimmed) return;
      // Only echo safe coded migration progress lines (never raw driver/exception messages, rule 3).
      if (/T-45 (progress:|quarantined|skipped application|business loan migration finished|business loan migration failed)/i.test(trimmed)) {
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
      else reject(new StepError(`Java migration runner exited with code ${code}.`));
    });
  });
}

async function run({ pool, cfg, opts }) {
  if (opts.mode === 'trial') {
    const runId = await startRun(pool, '04-loans-replay', opts.mode);
    const counts = {
      message: 'SKIPPED: trial mode runs masters only; pass --mode full for business loan replay'
    };
    await finishRun(pool, runId, 'SUCCESS', counts);
    return { runId, status: 'SKIPPED', counts };
  }

  const missingPartBTables = await findMissingPartBTables(pool);
  if (missingPartBTables.length > 0) {
    throw new StepError(`04-loans-replay requires T-34 / T-54 target tables; missing: ${missingPartBTables.join(', ')}`);
  }

  const [prereqRows] = await pool.query(
    `SELECT SUM(entity_kind = 'BRANCH') AS branches FROM sn_legacy.migration_id_map`
  );
  if (Number(prereqRows[0]?.branches || 0) === 0) {
    throw new StepError('04-loans-replay requires 03-masters to populate BRANCH mappings in sn_legacy.migration_id_map first.');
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
    SPRING_PROFILES_ACTIVE: 'migration',
    APP_JWT_SECRET: process.env.APP_JWT_SECRET || crypto.randomBytes(48).toString('base64'),
    FILE_STORE_SIGNING_KEY: process.env.FILE_STORE_SIGNING_KEY || crypto.randomBytes(24).toString('hex')
  };

  const jarPath = findPackagedJar(backendDir);
  if (jarPath) {
    await runJavaStreaming('java', ['-jar', jarPath, '--spring.profiles.active=migration'], backendDir, childEnv);
  } else if (process.platform === 'win32') {
    await runJavaStreaming('cmd.exe', ['/c', 'mvnw.cmd', '-o', '-q', 'spring-boot:run', '-Dspring-boot.run.profiles=migration'], backendDir, childEnv);
  } else {
    await runJavaStreaming('./mvnw', ['-o', '-q', 'spring-boot:run', '-Dspring-boot.run.profiles=migration'], backendDir, childEnv);
  }

  const [runRows] = await pool.query(
    `SELECT id, status, counts_json, error_summary
       FROM sn_legacy.migration_run
      WHERE step_name = '04-loans-replay'
      ORDER BY id DESC
      LIMIT 1`
  );
  if (!runRows.length) {
    throw new StepError('Java BusinessLoanMigrationRunner finished without recording a migration_run row.');
  }
  const latest = runRows[0];
  if (latest.status !== 'SUCCESS') {
    throw new StepError(`04-loans-replay Java runner ended with status ${latest.status}: ${latest.error_summary || 'UNKNOWN'}`);
  }
  const counts = typeof latest.counts_json === 'string' ? JSON.parse(latest.counts_json) : (latest.counts_json || {});
  return { runId: Number(latest.id), status: 'PASS', counts };
}

module.exports = { run };
