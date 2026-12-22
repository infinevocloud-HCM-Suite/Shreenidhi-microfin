const { startRun, finishRun } = require('../lib/db');

async function run({ pool, opts }) {
  const runId = await startRun(pool, '04-loans-replay', opts.mode);
  const counts = { message: 'SKIPPED — loan schedule rebuild (T-09) and receipt replay (T-08) are wired in T-13 / T-14' };
  await finishRun(pool, runId, 'SUCCESS', counts);
  return { runId, status: 'SKIPPED', counts };
}

module.exports = { run };
