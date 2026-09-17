import { test } from 'node:test'
import assert from 'node:assert/strict'
import { mkdtempSync, readFileSync, rmSync, writeFileSync } from 'node:fs'
import { tmpdir } from 'node:os'
import { join } from 'node:path'
import { initGrafanaSecrets } from './init-grafana-secrets.mjs'

test('random independent secrets, idempotent bootstrap and isolated test credentials', () => {
  const directory = mkdtempSync(join(tmpdir(), 'ltft-grafana-secrets-test-'))
  try {
    const first = initGrafanaSecrets(directory)
    const values = first.paths.map(path => readFileSync(path, 'utf8'))
    assert(first.created)
    assert(values.every(value => /^[a-f0-9]{64}$/.test(value)))
    assert.notEqual(values[0], values[1])
    assert(!initGrafanaSecrets(directory).created)
    assert.deepEqual(first.paths.map(path => readFileSync(path, 'utf8')), values)
    const isolated = initGrafanaSecrets(directory, true)
    assert(isolated.created)
    assert(isolated.paths.every(path => !first.paths.includes(path)))
    assert.notEqual(readFileSync(isolated.paths[0], 'utf8'), values[0])
  } finally { rmSync(directory, { recursive: true, force: true }) }
})

test('partial credentials are never silently rotated', () => {
  const directory = mkdtempSync(join(tmpdir(), 'ltft-grafana-secrets-test-'))
  try {
    const password = join(directory, 'grafana-admin-password')
    writeFileSync(password, 'existing-private-password')
    assert.throws(() => initGrafanaSecrets(directory), /Incomplete/)
    assert.equal(readFileSync(password, 'utf8'), 'existing-private-password')
  } finally { rmSync(directory, { recursive: true, force: true }) }
})
