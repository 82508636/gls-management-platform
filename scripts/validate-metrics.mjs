// P1.4.1: configuration audit, then optional real scrapes through the Docker network.
// No npm dependencies, host port publication, credentials or mutations.
import assert from 'node:assert/strict'
import { execFileSync } from 'node:child_process'
import { readFileSync } from 'node:fs'
import { fileURLToPath } from 'node:url'
import { validateDependencyMetrics } from './dependency-metrics-contract.mjs'

const root = fileURLToPath(new URL('../', import.meta.url))
const runtime = process.argv.includes('--runtime')
const dependencyTraffic = process.argv.includes('--dependency-traffic')
assert(!dependencyTraffic || runtime, '--dependency-traffic requires --runtime')
const compose = process.env.COMPOSE_FILE ? ['compose'] : ['compose', '-f', 'compose.yaml', '-f', 'compose.dev.yaml']
function docker(args) {
  return execFileSync('docker', [...compose, ...args], {
    cwd: root, encoding: 'utf8', timeout: 30_000, maxBuffer: 8 * 1024 * 1024,
    stdio: ['ignore', 'pipe', 'pipe'],
  })
}
function read(path) { return readFileSync(new URL('../' + path, import.meta.url), 'utf8') }
const config = JSON.parse(docker(['config', '--format', 'json']))
const services = Object.entries(config.services).filter(([, service]) =>
  service.build?.dockerfile?.startsWith('services/'))
assert.equal(services.length, 8, 'Expected the eight active Spring services')
const targets = []
for (const [name, service] of services) {
  const pom = read('services/' + name + '/pom.xml')
  assert.equal((pom.match(/<artifactId>micrometer-registry-prometheus<\/artifactId>/g) ?? []).length, 1,
    name + ': exactly one Prometheus registry declaration')
  assert.equal((pom.match(/<artifactId>spring-boot-starter-actuator<\/artifactId>/g) ?? []).length, 1,
    name + ': reuse the existing Actuator')
  assert(!pom.includes('simpleclient'), name + ': no legacy Prometheus client')
  const yaml = read('services/' + name + '/src/main/resources/application.yml')
  assert.match(yaml, /include: health,info,prometheus/, name)
  assert.match(yaml, /application: \$\{spring.application.name\}/, name)
  assert.match(yaml, /http.server.requests: 100ms,500ms,1s,5s/, name)
  const applicationPort = Number(Object.entries(service.environment).find(([key]) =>
    key.endsWith('_SERVICE_PORT') || key === 'API_GATEWAY_PORT')?.[1])
  assert(applicationPort > 0, name + ': application port required')
  if (name === 'api-gateway') {
    assert.match(yaml, /management:\s+server:\s+port: 9090/, name)
    assert.match(yaml, /path-tags:\s+enabled: false/, 'Raw gateway paths must not become metric tags')
    for (const port of service.ports ?? []) {
      assert.equal(port.host_ip, '127.0.0.1')
      assert.equal(port.target, 8090, 'Only the application listener can be published')
    }
    assert(service.healthcheck.test.join(' ').includes('/readyz'), 'Gateway readiness check must use the application listener')
  } else {
    assert.equal((service.ports ?? []).length, 0, name + ': must remain internal')
  }
  targets.push({ name, port: name === 'api-gateway' ? 9090 : applicationPort })
}
console.log('PASS configuration: 8 registries, native instrumentation, fixed buckets, internal ports')

function internalGet(name, port, path) {
  // HTTP/1.0 avoids chunk encoding; all arguments below are fixed test targets.
  assert.match(name, /^[a-z-]+$/)
  assert.match(path, /^\/[A-Za-z0-9_/?=.-]*$/)
  const command = "exec 3<>/dev/tcp/" + name + "/" + port
    + "; printf 'GET " + path + " HTTP/1.0\\r\\nHost: " + name
    + "\\r\\nConnection: close\\r\\n\\r\\n' >&3; cat <&3"
  const raw = docker(['exec', '-T', 'api-gateway', 'timeout', '15', 'bash', '-c', command])
  const split = raw.indexOf('\r\n\r\n')
  assert(split > 0, name + ': invalid HTTP response')
  return { status: Number(raw.match(/^HTTP\/\d\.\d (\d{3})/)?.[1]), body: raw.slice(split + 4) }
}

if (runtime) {
  for (const { name, port } of targets) {
    const probe = internalGet(name, port, '/actuator/health?vatNumber=PRIVATE-VAT-SENTINEL')
    assert.equal(probe.status, 200, name + ': health')
    const scrape = internalGet(name, port, '/actuator/prometheus')
    assert.equal(scrape.status, 200, name + ': scrape')
    for (const metric of ['jvm_memory_used_bytes', 'Metaspace', 'jvm_gc_',
      'http_server_requests_seconds_count', 'http_server_requests_seconds_sum',
      'http_server_requests_seconds_bucket', 'application="' + name + '"']) {
      assert(scrape.body.includes(metric), name + ': missing ' + metric)
    }
    if (name !== 'api-gateway') {
      assert(scrape.body.includes('hikaricp_connections'), name + ': Hikari pool metrics missing')
    }
    assert(!scrape.body.includes('PRIVATE-VAT-SENTINEL'), name + ': query data leaked into metrics')
    const series = scrape.body.split('\n').filter(line => line && !line.startsWith('#'))
      .map(line => line.match(/^([^\s{]+(?:\{.*\})?)\s/)?.[1])
    assert(series.every(Boolean), name + ': invalid Prometheus sample')
    assert.equal(new Set(series).size, series.length, name + ': duplicate metric samples')
    validateDependencyMetrics(scrape.body, name, { requireTraffic: dependencyTraffic })
    console.log('PASS internal scrape: ' + name)
  }
  for (const path of ['/actuator/prometheus', '/actuator/env', '/api/actuator/prometheus']) {
    const response = await fetch('http://127.0.0.1:8090' + path, { signal: AbortSignal.timeout(10_000) })
    assert([401, 403, 404].includes(response.status), 'Public gateway exposed ' + path)
    assert(!(await response.text()).includes('jvm_memory_used_bytes'))
  }
  console.log('PASS public gateway refuses metrics and technical endpoints')
} else {
  console.log('Runtime checks NOT RUN; use --runtime after rebuilding the services')
}
