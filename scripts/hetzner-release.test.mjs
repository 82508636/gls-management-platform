import {test} from 'node:test'
import assert from 'node:assert/strict'
import {spawnSync} from 'node:child_process'
import {fileURLToPath} from 'node:url'
import {mkdtempSync, writeFileSync, readFileSync, rmSync, existsSync} from 'node:fs'
import {tmpdir} from 'node:os'
import {join, delimiter} from 'node:path'

const root = fileURLToPath(new URL('../', import.meta.url))
const bash = process.platform === 'win32' ? 'C:/Program Files/Git/bin/bash.exe' : 'bash'
const script = 'deploy/hetzner/release.sh'

function run(...args) {
  const result = spawnSync(bash, [script, ...args], {cwd: root, encoding: 'utf8'})
  if (result.error) throw result.error
  return result
}

test('release script has valid shell syntax', () => {
  const result = spawnSync(bash, ['-n', script], {cwd: root, encoding: 'utf8'})
  if (result.error) throw result.error
  assert.equal(result.status, 0, result.stderr)
})

test('deployment is blocked before attempting to contact infrastructure', () => {
  for (const args of [['--apply'], ['--apply', 'anything']]) {
    const result = run(...args)
    assert.equal(result.status, 3)
    assert.match(result.stderr, /Publicação bloqueada/)
  }
})

test('preflight fails closed on missing configuration and unsupported commands', () => {
  assert.equal(run('--check', 'missing.json', 'compose.production.yaml', 'missing.env').status, 2)
  assert.equal(run('--check').status, 2)
  assert.equal(run('--unknown').status, 2)
  assert.equal(run('--help').status, 0)
})

const jqAvailable = spawnSync('jq', ['--version'], {encoding: 'utf8'}).status === 0
test('preflight validates digests, required services, healthchecks and disabled Flyway',
  {skip: process.platform === 'win32'}, () => {
    assert.equal(jqAvailable, true, 'jq is required for the Linux preflight test')
    const dir = mkdtempSync(join(tmpdir(), 'ltft-release-test-'))
    try {
      const marker = join(dir, 'docker-called')
      const compose = join(dir, 'compose.production.yaml')
      const envFile = join(dir, 'production.env')
      const manifestFile = join(dir, 'manifest.json')
      const digest = 'a'.repeat(64)
      const names = ['api-gateway', 'catalog-service', 'customer-service', 'identity-service',
        'pickup-service', 'pricing-service', 'shipment-service', 'supplier-service', 'workforce-service', 'frontend']
      const manifest = {commit: 'b'.repeat(40), images: Object.fromEntries(names.map(name =>
        [name, `ghcr.io/82508636/ltft-${name}@sha256:${digest}`]))}
      const services = Object.fromEntries(names.filter(name => name !== 'supplier-service').map(name => [name, {
        image: manifest.images[name], healthcheck: {test: ['CMD', 'true']},
        environment: {SPRING_FLYWAY_ENABLED: 'false'},
      }]))
      writeFileSync(compose, 'services: {}\n')
      writeFileSync(envFile, '# fixture only\n')
      // The mock accepts only a read-only Compose config operation.
      writeFileSync(join(dir, 'docker'), '#!/bin/sh\ncase " $* " in *" config --format json "*) ;; *) exit 91;; esac\nprintf x >> "$TEST_DOCKER_MARKER"\nprintf "%s" "$TEST_COMPOSE_JSON"\n', {mode: 0o755})
      const invoke = () => spawnSync(bash, [script, '--check', manifestFile, compose, envFile], {
        cwd: root, encoding: 'utf8', env: {...process.env, PATH: dir + delimiter + process.env.PATH,
          TEST_DOCKER_MARKER: marker, TEST_COMPOSE_JSON: JSON.stringify({services})},
      })
      writeFileSync(manifestFile, JSON.stringify(manifest))
      let result = invoke()
      assert.equal(result.status, 0, result.stderr)
      assert.equal(readFileSync(marker, 'utf8'), 'x')

      services['customer-service'].environment.SPRING_FLYWAY_ENABLED = 'true'
      result = invoke()
      assert.equal(result.status, 2)
      services['customer-service'].environment.SPRING_FLYWAY_ENABLED = 'false'
      delete services['shipment-service'].healthcheck
      result = invoke()
      assert.equal(result.status, 2)

      const callsBefore = readFileSync(marker, 'utf8')
      manifest.images.frontend = `ghcr.io/untrusted/ltft-frontend@sha256:${digest}`
      writeFileSync(manifestFile, JSON.stringify(manifest))
      result = invoke()
      assert.equal(result.status, 2)
      assert.equal(readFileSync(marker, 'utf8'), callsBefore)
      assert.equal(existsSync(marker), true)
    } finally {
      // Only the unique directory created by this test is removed.
      rmSync(dir, {recursive: true, force: true})
    }
  })
