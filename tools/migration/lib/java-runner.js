const fs = require('node:fs');
const path = require('node:path');
const crypto = require('node:crypto');
const { spawn } = require('node:child_process');
const { REPO_ROOT, MIGRATION_ROOT, StepError } = require('./db');

/** Local rehearsal FileStore (T-29 rule 18): `tools/migration/work/files`, git-ignored, removed by `01-restore`. */
const REHEARSAL_FILE_STORE_DIR = path.join(MIGRATION_ROOT, 'work', 'files');

function findPackagedJar(backendDir) {
  const targetDir = path.join(backendDir, 'target');
  if (!fs.existsSync(targetDir)) return null;
  const jars = fs.readdirSync(targetDir)
    .filter((f) => /^microfin-.*\.jar$/.test(f) && !f.startsWith('original-'))
    .sort();
  return jars.length ? path.join(targetDir, jars[jars.length - 1]) : null;
}

function runJavaStreaming(cmd, args, cwd, env, logPattern) {
  return new Promise((resolve, reject) => {
    const child = spawn(cmd, args, { cwd, env, stdio: ['ignore', 'pipe', 'pipe'] });
    const pushLine = (line) => {
      const trimmed = line.trim();
      if (!trimmed) return;
      // Only echo safe coded migration progress lines (never raw driver/exception messages, rule 3).
      if (logPattern.test(trimmed)) {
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

async function launchMigrationRunner(cfg, scope, logPattern, extraArgs = []) {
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
    APP_MIGRATION_SCOPE: scope,
    APP_JWT_SECRET: process.env.APP_JWT_SECRET || crypto.randomBytes(48).toString('base64'),
    FILE_STORE_SIGNING_KEY: process.env.FILE_STORE_SIGNING_KEY || crypto.randomBytes(24).toString('hex'),
    // T-29 rule 18: a local rehearsal stores files under the git-ignored work folder, cleared by 01-restore.
    FILE_STORE_DIR: process.env.FILE_STORE_DIR || REHEARSAL_FILE_STORE_DIR
  };

  const allArgs = ['--spring.profiles.active=migration', `--app.migration.scope=${scope}`, ...extraArgs];
  const jarPath = findPackagedJar(backendDir);
  if (jarPath) {
    await runJavaStreaming(
      'java',
      ['-jar', jarPath, ...allArgs],
      backendDir,
      childEnv,
      logPattern
    );
  } else if (process.platform === 'win32') {
    await runJavaStreaming(
      'cmd.exe',
      ['/c', 'mvnw.cmd', '-o', '-q', 'spring-boot:run', '-Dspring-boot.run.profiles=migration',
        `-Dspring-boot.run.arguments=${allArgs.join(' ')}`],
      backendDir,
      childEnv,
      logPattern
    );
  } else {
    await runJavaStreaming(
      './mvnw',
      ['-o', '-q', 'spring-boot:run', '-Dspring-boot.run.profiles=migration',
        `-Dspring-boot.run.arguments=${allArgs.join(' ')}`],
      backendDir,
      childEnv,
      logPattern
    );
  }
}

module.exports = { findPackagedJar, launchMigrationRunner, REHEARSAL_FILE_STORE_DIR };
