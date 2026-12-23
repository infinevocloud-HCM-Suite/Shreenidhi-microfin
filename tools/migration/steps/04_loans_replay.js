const { startRun, finishRun } = require('../lib/db');

// Part B of T-45 (business applications, loans and the replay through the ledger) is not built yet:
// it needs T-34 and T-54 on develop (spec §1). Until that delivery this step copies nothing and says so,
// so `--step all` still runs 01 → 05 in order and 05-compare reports the loans as not compared.
const NOT_BUILT = 'SKIPPED: Part B (business applications and loans) is not built yet';

async function run({ pool, opts }) {
  const runId = await startRun(pool, '04-loans-replay', opts.mode);
  const counts = { message: NOT_BUILT };
  await finishRun(pool, runId, 'SUCCESS', counts);
  return { runId, status: 'SKIPPED', counts };
}

module.exports = { run };
