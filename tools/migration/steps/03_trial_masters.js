const { startRun, finishRun, safeErrorText } = require('../lib/db');
const { syncSettingsWithAudit, copyLocations } = require('../lib/masters-sync');

async function run({ pool, opts }) {
  const runId = await startRun(pool, '03-trial-masters', opts.mode);
  const conn = await pool.getConnection();
  try {
    await conn.beginTransaction();

    const settingsCounts = await syncSettingsWithAudit(conn, opts.loanType);
    const { counts: locCounts } = await copyLocations(conn, pool, runId, {
      sampleLimit: opts.sampleLimit,
      recordIdMap: false
    });

    await conn.commit();

    const counts = {
      ...settingsCounts,
      ...locCounts
    };
    await finishRun(pool, runId, 'SUCCESS', counts);
    return { runId, status: 'PASS', counts };
  } catch (err) {
    await conn.rollback();
    await finishRun(pool, runId, 'FAILED', null, safeErrorText(err));
    throw err;
  } finally {
    conn.release();
  }
}

module.exports = { run };
