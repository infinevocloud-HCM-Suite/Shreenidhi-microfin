const fs = require('fs');
const path = require('path');
const mysql = require('mysql2/promise');

const REPO_ROOT = path.resolve(__dirname, '..', '..', '..');
const MIGRATION_ROOT = path.resolve(__dirname, '..');

class GuardError extends Error {
  constructor(message) {
    super(message);
    this.name = 'GuardError';
    this.exitCode = 2;
  }
}

// An error whose message this tooling wrote itself: step names, table names, counts, coded keys.
// Only these messages (and GuardError's) may be printed or stored (T-45 rule 3).
class StepError extends Error {
  constructor(message) {
    super(message);
    this.name = 'StepError';
  }
}

// What may be printed or stored about a failure. A driver or MySQL message can quote the offending
// value ("Duplicate entry '<phone>'"), so for those only the error code is kept (T-45 rule 3).
function safeErrorText(err) {
  if (!err) return 'ERROR UNKNOWN';
  if (err instanceof GuardError || err instanceof StepError) return err.message;
  if (err.sqlState || err.errno || (typeof err.code === 'string' && err.code.startsWith('ER_'))) {
    return `DB_ERROR ${err.code || 'UNKNOWN'} (errno ${err.errno ?? 'n/a'})`;
  }
  return `ERROR ${err.code || err.name || 'UNKNOWN'}`;
}

function loadEnvFile(rootDir = REPO_ROOT) {
  const envPath = path.join(rootDir, '.env');
  if (!fs.existsSync(envPath)) return false;
  const lines = fs.readFileSync(envPath, 'utf8').split(/\r?\n/);
  for (const raw of lines) {
    const line = raw.trim();
    if (!line || line.startsWith('#')) continue;
    const eq = line.indexOf('=');
    if (eq <= 0) continue;
    const key = line.slice(0, eq).trim();
    let val = line.slice(eq + 1).trim();
    if ((val.startsWith('"') && val.endsWith('"')) || (val.startsWith("'") && val.endsWith("'"))) {
      val = val.slice(1, -1);
    }
    if (process.env[key] === undefined || process.env[key] === '') {
      process.env[key] = val;
    }
  }
  return true;
}

function parseCliArgs(argv) {
  const opts = {
    step: 'all',
    mode: 'trial',
    target: 'local',
    loanType: 'all',
    dump: null,
    sampleLimit: 5,
    fileSampleLimit: null,
    confirmBackup: null,
    requirePartB: false,
    help: false
  };
  for (let i = 0; i < argv.length; i++) {
    const arg = argv[i];
    if (arg === '--help' || arg === '-h') opts.help = true;
    else if (arg === '--step') opts.step = argv[++i] || '';
    else if (arg === '--mode') opts.mode = (argv[++i] || '').toLowerCase();
    else if (arg === '--target') opts.target = (argv[++i] || '').toLowerCase();
    else if (arg === '--loan-type') opts.loanType = (argv[++i] || '').toLowerCase();
    else if (arg === '--dump') opts.dump = argv[++i] || null;
    else if (arg === '--sample-limit') opts.sampleLimit = Number(argv[++i]);
    else if (arg === '--file-sample-limit') opts.fileSampleLimit = Number(argv[++i]);
    else if (arg === '--confirm-backup') opts.confirmBackup = argv[++i] || null;
    else if (arg === '--require-part-b') opts.requirePartB = true;
    else throw new GuardError(`Unknown argument: ${arg}`);
  }
  if (!['trial', 'full'].includes(opts.mode)) {
    throw new GuardError(`Invalid --mode '${opts.mode}'; expected trial or full`);
  }
  if (!['local', 'prod'].includes(opts.target)) {
    throw new GuardError(`Invalid --target '${opts.target}'; expected local or prod`);
  }
  if (!['business', 'group', 'all'].includes(opts.loanType)) {
    throw new GuardError(`Invalid --loan-type '${opts.loanType}'; expected business, group, or all`);
  }
  if (!Number.isInteger(opts.sampleLimit) || opts.sampleLimit < 1 || opts.sampleLimit > 1000) {
    throw new GuardError(`Invalid --sample-limit '${opts.sampleLimit}'; expected integer 1..1000`);
  }
  if (opts.fileSampleLimit !== null && (!Number.isInteger(opts.fileSampleLimit) || opts.fileSampleLimit < 1 || opts.fileSampleLimit > 5000)) {
    throw new GuardError(`Invalid --file-sample-limit '${opts.fileSampleLimit}'; expected integer 1..5000`);
  }
  return opts;
}

function isLocalHost(host) {
  const h = String(host || '').trim().toLowerCase();
  return h === 'localhost' || h === '127.0.0.1' || h === '::1';
}

function validateGuardrails(opts, env = process.env) {
  const host = (env.DB_HOST || 'localhost').trim();
  const port = Number(env.DB_PORT || 3306);
  const user = (env.FLYWAY_USER || '').trim();
  const password = env.FLYWAY_PASSWORD || '';
  const appUser = (env.DB_USER || 'sn_app').trim();

  if (!user || !password) {
    throw new GuardError('FLYWAY_USER and FLYWAY_PASSWORD must be set (never fall back to runtime sn_app credentials).');
  }
  if (user.toLowerCase() === 'sn_app' || (appUser && user.toLowerCase() === appUser.toLowerCase())) {
    throw new GuardError(`Refusing migration run as runtime user '${user}'. Use the privileged FLYWAY_USER.`);
  }
  if (!isLocalHost(host) && opts.target !== 'prod') {
    throw new GuardError(`Refusing non-local DB_HOST '${host}' without --target prod.`);
  }
  if (opts.target === 'prod') {
    if (opts.mode !== 'full') {
      throw new GuardError('--target prod requires --mode full (trial mode is local-only).');
    }
    if (!opts.confirmBackup || !String(opts.confirmBackup).trim()) {
      throw new GuardError('--target prod requires --confirm-backup <backup-id> before proceeding.');
    }
  }
  if (!Number.isInteger(port) || port < 1 || port > 65535) {
    throw new GuardError(`Invalid DB_PORT '${env.DB_PORT}'.`);
  }
  return { host, port, user, password, appUser };
}

function createPool(cfg, database = undefined) {
  return mysql.createPool({
    host: cfg.host,
    port: cfg.port,
    user: cfg.user,
    password: cfg.password,
    database,
    timezone: '+05:30',
    ssl: isLocalHost(cfg.host) ? { rejectUnauthorized: false } : { rejectUnauthorized: true },
    waitForConnections: true,
    connectionLimit: 4,
    dateStrings: true
  });
}

async function startRun(pool, stepName, mode) {
  const [res] = await pool.execute(
    `INSERT INTO sn_legacy.migration_run (step_name, mode, started_at, status)
     VALUES (?, ?, NOW(3), 'RUNNING')`,
    [stepName, mode.toUpperCase()]
  );
  return res.insertId;
}

async function finishRun(pool, runId, status, counts, errorSummary = null) {
  await pool.execute(
    `UPDATE sn_legacy.migration_run
        SET finished_at = NOW(3), status = ?, counts_json = ?, error_summary = ?
      WHERE id = ?`,
    [status, counts ? JSON.stringify(counts) : null, errorSummary ? String(errorSummary).slice(0, 1000) : null, runId]
  );
}

function formatLocationCode(rawCode, prefix, id, width) {
  if (rawCode) {
    const cleaned = String(rawCode).trim().toUpperCase();
    if (/^[A-Z][A-Z0-9]{1,9}$/.test(cleaned)) return cleaned;
  }
  return `${prefix}${String(id).padStart(width, '0')}`;
}

module.exports = {
  REPO_ROOT,
  MIGRATION_ROOT,
  GuardError,
  StepError,
  safeErrorText,
  loadEnvFile,
  parseCliArgs,
  isLocalHost,
  validateGuardrails,
  createPool,
  startRun,
  finishRun,
  formatLocationCode
};
