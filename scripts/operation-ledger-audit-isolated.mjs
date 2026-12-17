// Exercises the read-only auditor against an entirely disposable PostgreSQL.
// The database has no external network, no published ports and only tmpfs data.
import assert from 'node:assert/strict'
import { execFileSync, spawnSync } from 'node:child_process'
import { existsSync, mkdtempSync, rmSync } from 'node:fs'
import { tmpdir } from 'node:os'
import { basename, dirname, join, resolve } from 'node:path'
import { fileURLToPath } from 'node:url'
import { randomBytes } from 'node:crypto'

const root = fileURLToPath(new URL('../', import.meta.url))
const tempRoot = resolve(tmpdir())
const tempPath = mkdtempSync(join(tempRoot, 'ltft-ledger-audit-'))
const name = `ltft-ledger-audit-${randomBytes(12).toString('hex')}`
const javaHome = process.env.JAVA_HOME || join(root, '.tools', 'jdk-21')
const javac = join(javaHome, 'bin', process.platform === 'win32' ? 'javac.exe' : 'javac')
const driver = process.env.LTFT_TEST_POSTGRES_JDBC_JAR || join(root, '.m2', 'repository', 'org', 'postgresql', 'postgresql', '42.7.7', 'postgresql-42.7.7.jar')
const javaSource = join(root, 'tools', 'pricing-data-migrator', 'src', 'main', 'java', 'pt', 'glsmanagement', 'migration', 'OperationLedgerAudit.java')
const legacySource = join(root, 'tools', 'pricing-data-migrator', 'src', 'main', 'java', 'pt', 'glsmanagement', 'migration', 'LegacyOperationLedgerMigrator.java')
const legacyHarness = join(root, 'tools', 'pricing-data-migrator', 'src', 'test', 'java', 'pt', 'glsmanagement', 'migration', 'LegacyOperationLedgerMigratorTestHarness.java')
const secret = 'only-for-disposable-audit-test'
const admin = 'audit_admin'
const reader = 'audit_reader'
let started = false
const run = (args, options = {}) => execFileSync('docker', args, {
  encoding: 'utf8', stdio: [options.input === undefined ? 'ignore' : 'pipe', 'pipe', 'pipe'], ...options
}).trim()
const sql = query => run(['exec', '-i', name, 'psql', '-U', admin, '-d', 'ledger_audit', '-v', 'ON_ERROR_STOP=1', '-At'], { input: query })
try {
  assert(existsSync(driver), 'Driver PostgreSQL 42.7.7 ausente: definir LTFT_TEST_POSTGRES_JDBC_JAR.')
  execFileSync(javac, ['-d', tempPath, javaSource, legacySource, legacyHarness], { stdio: 'pipe' })
  run(['run', '--pull', 'never', '--detach', '--rm', '--name', name, '--network', 'none', '--label', 'ltft.disposable-ledger-audit=true',
    '--tmpfs', '/var/lib/postgresql/data', '--memory', '128m', '--cpus', '0.30',
    '-e', `POSTGRES_USER=${admin}`, '-e', `POSTGRES_PASSWORD=${secret}`, '-e', 'POSTGRES_DB=ledger_audit',
    'postgres:16-alpine', '-c', 'shared_buffers=16MB', '-c', 'max_connections=20'])
  started = true
  const info = JSON.parse(run(['inspect', name]))[0]
  assert.equal(info.Config.Labels['ltft.disposable-ledger-audit'], 'true')
  assert.equal(info.HostConfig.NetworkMode, 'none')
  assert(Object.hasOwn(info.HostConfig.Tmpfs ?? {}, '/var/lib/postgresql/data'))
  assert.equal(Object.keys(info.HostConfig.PortBindings ?? {}).length, 0)
  const deadline = Date.now() + 180000
  while (true) {
    // The image briefly starts a socket-only server while bootstrapping; wait
    // for the final TCP listener used by the auditor, not that temporary one.
    const ready = spawnSync('docker', ['exec', name, 'pg_isready', '-h', '127.0.0.1', '-U', admin, '-d', 'ledger_audit'], { stdio: 'ignore' })
    if (ready.status === 0) break
    assert(Date.now() < deadline, 'PostgreSQL temporário não ficou pronto.')
    await new Promise(resolve => setTimeout(resolve, 2000))
  }
  sql(`CREATE TABLE request_operations (state text NOT NULL, created_at timestamptz NOT NULL, response_body bytea);
       INSERT INTO request_operations VALUES
       ('COMPLETE', now(), decode('001122', 'hex')),
       ('PENDING', now(), NULL), ('UNKNOWN', now() - interval '2 days', NULL),
       ('EXPIRED', now() - interval '2 days', NULL), ('not-a-known-state', now(), NULL);
       CREATE ROLE ${reader} LOGIN PASSWORD '${secret}'; GRANT CONNECT ON DATABASE ledger_audit TO ${reader};
       GRANT USAGE ON SCHEMA public TO ${reader}; GRANT SELECT ON request_operations TO ${reader};`)
  const java = ['run', '--pull', 'never', '--rm', '--network', `container:${name}`,
    '--mount', `type=bind,source=${tempPath},target=/classes,readonly`,
    '--mount', `type=bind,source=${driver},target=/postgresql.jar,readonly`,
    '-e', 'LTFT_SOURCE_JDBC_URL=jdbc:postgresql://127.0.0.1:5432/ledger_audit',
    '-e', `LTFT_SOURCE_USER=${reader}`, '-e', `LTFT_SOURCE_PASSWORD=${secret}`,
    'eclipse-temurin:21-jre', 'java', '-cp', '/classes:/postgresql.jar', 'pt.glsmanagement.migration.OperationLedgerAudit']
  const firstAudit = spawnSync('docker', java, { encoding: 'utf8' })
  if (firstAudit.status !== 0) {
    // This container contains only synthetic test users and data.
    const logs = spawnSync('docker', ['logs', '--tail', '8', name], { encoding: 'utf8' })
    process.stderr.write((logs.stdout ?? '') + (logs.stderr ?? ''))
    throw new Error(`Auditoria isolada falhou: ${firstAudit.stderr.trim()}`)
  }
  const output = firstAudit.stdout
  for (const expected of [
    'state=COMPLETE entries=1 within_replay_window=1 recent_pending=0 with_response_body=1',
    'state=PENDING entries=1 within_replay_window=0 recent_pending=1 with_response_body=0',
    'state=UNKNOWN entries=1', 'state=EXPIRED entries=1', 'state=OTHER entries=1',
    'total_entries=5', 'NOT_AUTHORIZATION_FOR_CUTOVER']) assert(output.includes(expected), `Falta ${expected}`)
  assert(!output.includes(secret) && !output.includes('001122') && !output.includes('not-a-known-state'))
  assert.equal(sql('SELECT count(*) FROM request_operations'), '5')
  sql(`REVOKE SELECT ON request_operations FROM ${reader}`)
  const denied = spawnSync('docker', java, { encoding: 'utf8' })
  assert.notEqual(denied.status, 0)
  assert(denied.stderr.includes('LEDGER_AUDIT_FAILED'))
  assert(!denied.stderr.includes(secret))
  assert.equal(sql('SELECT count(*) FROM request_operations'), '5')
  const migrationTest = run(['run', '--pull', 'never', '--rm', '--network', `container:${name}`,
    '--mount', `type=bind,source=${tempPath},target=/classes,readonly`,
    '--mount', `type=bind,source=${driver},target=/postgresql.jar,readonly`,
    '-e', 'LTFT_TEST_DB_URL=jdbc:postgresql://127.0.0.1:5432/ledger_audit',
    '-e', `LTFT_TEST_DB_USER=${admin}`, '-e', `LTFT_TEST_DB_PASSWORD=${secret}`,
    'eclipse-temurin:21-jre', 'java', '-cp', '/classes:/postgresql.jar', 'pt.glsmanagement.migration.LegacyOperationLedgerMigratorTestHarness'])
  assert(migrationTest.includes('PASS: janelas, timestamps futuros, estados, colisões, locks e transações do ledger.'))
  console.log(migrationTest)
  console.log('PASS: auditoria apenas agregada, sem alteração de dados; falha fechada sem permissão SELECT.')
} finally {
  if (started) run(['stop', '--time', '20', name])
  // This exact directory was freshly created above, immediately below tempRoot.
  if (dirname(tempPath) === tempRoot && basename(tempPath).startsWith('ltft-ledger-audit-'))
    rmSync(tempPath, { recursive: true, force: true })
}
