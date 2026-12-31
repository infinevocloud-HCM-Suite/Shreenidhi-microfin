const fs = require('fs');
const path = require('path');
const { MIGRATION_ROOT, GuardError, createPool, startRun, finishRun, safeErrorText } = require('../lib/db');
const { streamSqlIntoSchema } = require('../lib/mysql-cli');
const { REHEARSAL_FILE_STORE_DIR } = require('../lib/java-runner');

const WORK_DIR = path.join(MIGRATION_ROOT, 'work');
const DECISIONS_FILE = path.join(WORK_DIR, 'decisions.json');
const STAGING_SQL = path.join(MIGRATION_ROOT, 'sql', '00_staging_tables.sql');

async function ensureLegacySchemaAsRootIfNeeded(cfg, opts) {
  if (opts.target !== 'local') return;
  const rootPass = process.env.MYSQL_ROOT_PASSWORD || '';
  if (!rootPass) {
    throw new GuardError(
      `User '${cfg.user}' lacks privileges on sn_legacy. Grant ALL PRIVILEGES ON sn_legacy.* to '${cfg.user}'@'%' or set MYSQL_ROOT_PASSWORD in .env for local restore.`
    );
  }
  const rootUser = (process.env.MYSQL_ROOT_USER || 'root').trim();
  if (!/^[A-Za-z0-9_.-]+$/.test(cfg.user)) {
    throw new GuardError(`Invalid FLYWAY_USER identifier: ${cfg.user}`);
  }
  const rootPool = createPool({ ...cfg, user: rootUser, password: rootPass });
  try {
    await rootPool.query('DROP DATABASE IF EXISTS sn_legacy');
    await rootPool.query('CREATE DATABASE sn_legacy CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci');
    await rootPool.query(`GRANT ALL PRIVILEGES ON sn_legacy.* TO '${cfg.user}'@'%'`);
    await rootPool.query('FLUSH PRIVILEGES');
  } finally {
    await rootPool.end();
  }
}

async function exportExistingDecisions(pool) {
  const [tables] = await pool.query(
    `SELECT COUNT(*) AS cnt
       FROM information_schema.tables
      WHERE table_schema = 'sn_legacy' AND table_name = 'migration_decision'`
  );
  if (tables[0].cnt === 0) return 0;

  const [rows] = await pool.query(
    `SELECT loan_type, entity_kind, legacy_key, figure, chosen_source, chosen_value, reason, decided_at
       FROM sn_legacy.migration_decision
      ORDER BY id`
  );
  // An empty table after a half-failed restore must not wipe the saved decisions (decision 9).
  if (rows.length === 0 && fs.existsSync(DECISIONS_FILE)) return 0;
  fs.mkdirSync(WORK_DIR, { recursive: true });
  fs.writeFileSync(DECISIONS_FILE, JSON.stringify(rows, null, 2));
  return rows.length;
}

async function importSavedDecisions(pool) {
  if (!fs.existsSync(DECISIONS_FILE)) return 0;
  const rows = JSON.parse(fs.readFileSync(DECISIONS_FILE, 'utf8'));
  let count = 0;
  for (const r of rows) {
    await pool.execute(
      `INSERT INTO sn_legacy.migration_decision
         (loan_type, entity_kind, legacy_key, figure, chosen_source, chosen_value, reason, decided_at)
       VALUES (?, ?, ?, ?, ?, ?, ?, ?)
       ON DUPLICATE KEY UPDATE
         chosen_source = VALUES(chosen_source),
         chosen_value = VALUES(chosen_value),
         reason = VALUES(reason),
         decided_at = VALUES(decided_at)`,
      [r.loan_type, r.entity_kind, r.legacy_key, r.figure, r.chosen_source, r.chosen_value || null, r.reason, r.decided_at]
    );
    count++;
  }
  return count;
}

async function run({ pool, cfg, opts }) {
  // sn_legacy never exists in production (T-45 rule 2): the restore is a local step only.
  if (opts.target !== 'local') {
    throw new GuardError('01-restore runs only against the local database: sn_legacy is never created in production.');
  }
  if (!opts.dump || !fs.existsSync(opts.dump) || !fs.statSync(opts.dump).isFile()) {
    throw new GuardError(`Dump file not found or unreadable: ${opts.dump || '(missing --dump)'}`);
  }

  const exportedDecisions = await exportExistingDecisions(pool);

  try {
    await pool.query('DROP DATABASE IF EXISTS sn_legacy');
    await pool.query('CREATE DATABASE sn_legacy CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci');
  } catch (err) {
    if (err && (err.code === 'ER_DBACCESS_DENIED_ERROR' || err.errno === 1044)) {
      await ensureLegacySchemaAsRootIfNeeded(cfg, opts);
    } else {
      throw err;
    }
  }

  await streamSqlIntoSchema(cfg, 'sn_legacy', opts.dump, { disableFkChecks: true });
  await streamSqlIntoSchema(cfg, 'sn_legacy', STAGING_SQL, { disableFkChecks: false });

  // T-29 rule 18: files copied in an earlier rehearsal go when the rehearsal database is recreated.
  // Only the default rehearsal store is cleared; a FILE_STORE_DIR chosen by the operator is theirs to manage.
  if (!process.env.FILE_STORE_DIR) {
    fs.rmSync(REHEARSAL_FILE_STORE_DIR, { recursive: true, force: true });
  }

  const runId = await startRun(pool, '01-restore', opts.mode);
  try {
    const restoredDecisions = await importSavedDecisions(pool);
    const [tblRows] = await pool.query(
      `SELECT COUNT(*) AS cnt
         FROM information_schema.tables
        WHERE table_schema = 'sn_legacy'
          AND table_name NOT IN ('migration_run', 'migration_diff', 'migration_decision', 'migration_id_map')`
    );
    const counts = {
      legacyTablesLoaded: Number(tblRows[0].cnt),
      exportedDecisions,
      restoredDecisions
    };
    await finishRun(pool, runId, 'SUCCESS', counts);
    return { runId, status: 'PASS', counts };
  } catch (err) {
    await finishRun(pool, runId, 'FAILED', null, safeErrorText(err));
    throw err;
  }
}

module.exports = { run };
