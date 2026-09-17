// P1.4.2: static audit by default; real collection with --runtime.
// --failure-drill is intentionally restricted to the isolated Compose test project.
import assert from 'node:assert/strict'
import { execFileSync } from 'node:child_process'
import { readFileSync } from 'node:fs'
import { fileURLToPath } from 'node:url'

const root = fileURLToPath(new URL('../', import.meta.url))
const compose = process.env.COMPOSE_FILE ? ['compose'] : ['compose', '-f', 'compose.yaml', '-f', 'compose.dev.yaml']
function docker(...args) {
  return execFileSync('docker', [...compose, '--profile', 'observability', ...args], {
    cwd: root, encoding: 'utf8', timeout: 60_000, maxBuffer: 8 * 1024 * 1024,
    stdio: ['ignore', 'pipe', 'pipe'],
  })
}
const config = JSON.parse(docker('config', '--format', 'json'))
const collector = config.services.prometheus
assert(collector, 'Prometheus service missing')
assert.match(collector.image, /^prom\/prometheus:v\d+\.\d+\.\d+$/)
assert.deepEqual(collector.profiles, ['monitoring', 'observability'])
assert(!collector.depends_on, 'Collector must start even when targets are unavailable')
assert(Number(collector.cpus) > 0 && collector.mem_limit > 0 && collector.pids_limit > 0)
assert(collector.read_only)
assert(collector.cap_drop.includes('ALL'))
assert(collector.security_opt.includes('no-new-privileges:true'))
assert(collector.logging.options['max-size'] && collector.logging.options['max-file'])
assert.equal(collector.ports.length, 1)
assert.equal(collector.ports[0].host_ip, '127.0.0.1')
assert.equal(collector.ports[0].target, 9090)
assert(!JSON.stringify(collector).includes('docker.sock'), 'No Docker socket access')
const applicationServices = Object.entries(config.services).filter(([, s]) => s.build?.dockerfile?.startsWith('services/'))
for (const [name, service] of Object.entries(config.services)) {
  assert(!Object.keys(service.depends_on ?? {}).includes('prometheus'), name + ' must not depend on monitoring')
}
const targetText = readFileSync(new URL('../infra/prometheus/targets.yml', import.meta.url), 'utf8')
const targets = [...targetText.matchAll(/targets: \['([a-z-]+):(\d+)'\]\s+labels: \{ service: ([a-z-]+) \}/g)]
  .map(([, name, port, label]) => ({ name, port: Number(port), label }))
assert.equal(targets.length, 8)
assert.equal(new Set(targets.map(t => t.name)).size, 8)
assert.deepEqual(targets.map(t => t.name).sort(), applicationServices.map(([name]) => name).sort())
for (const target of targets) {
  assert.equal(target.label, target.name)
  const environment = config.services[target.name].environment
  const port = target.name === 'api-gateway' ? 9090 : Number(Object.entries(environment)
    .find(([key]) => key.endsWith('_SERVICE_PORT'))?.[1])
  assert.equal(target.port, port, target.name + ': incorrect scrape port')
}
assert.match(targetText, /sample_limit: 10000/)
assert.match(targetText, /body_size_limit: 5MB/)
const startScript = readFileSync(new URL('../infra/prometheus/start.sh', import.meta.url), 'utf8')
assert(!startScript.includes('\r'), 'Prometheus entrypoint must use LF line endings')
assert(startScript.includes('/bin/promtool check config'))
assert(!startScript.includes('--web.enable-admin-api'))
assert(!startScript.includes('--web.enable-lifecycle'))
for (const setting of ['SCRAPE_INTERVAL', 'SCRAPE_TIMEOUT', 'RETENTION_TIME', 'RETENTION_SIZE']) {
  assert(collector.environment['PROMETHEUS_' + setting], 'Missing ' + setting)
  assert(startScript.includes('$PROMETHEUS_' + setting), 'Unused ' + setting)
}
const isTest = config.name === 'gls-management-platform-test'
if (isTest) {
  assert(collector.tmpfs.some(path => path.startsWith('/prometheus:size=')), 'Test history must be bounded and disposable')
  assert(!collector.volumes.some(volume => volume.target === '/prometheus'))
} else {
  assert(collector.volumes.some(volume => volume.target === '/prometheus' && volume.type === 'volume'), 'Development history must persist')
}
console.log('PASS Prometheus configuration: 8 DNS targets, optional collector, resource limits, isolated storage')

if (process.argv.includes('--config-check')) {
  console.log(docker('run', '--rm', '--no-deps', 'prometheus', '--check').trim())
  console.log(docker('run', '--rm', '--no-deps', '-e', 'PROMETHEUS_SCRAPE_INTERVAL=15s',
    '-e', 'PROMETHEUS_SCRAPE_TIMEOUT=5s', '-e', 'PROMETHEUS_RETENTION_TIME=2d',
    '-e', 'PROMETHEUS_RETENTION_SIZE=128MB', 'prometheus', '--check').trim())
  for (const [overrides, expectedError] of [
    [['PROMETHEUS_SCRAPE_INTERVAL=0s'], /Invalid Prometheus duration/],
    [['PROMETHEUS_RETENTION_SIZE=0MB'], /Invalid Prometheus retention size/],
    [['PROMETHEUS_RETENTION_TIME=invalid'], /Invalid Prometheus duration/],
    [['PROMETHEUS_SCRAPE_INTERVAL=1s', 'PROMETHEUS_SCRAPE_TIMEOUT=10s'], /scrape timeout.*scrape interval/i],
  ]) {
    assert.throws(() => docker('run', '--rm', '--no-deps', ...overrides.flatMap(value => ['-e', value]),
      'prometheus', '--check'), error => error.status === 1 && expectedError.test(error.stdout + error.stderr),
    'Invalid collector configuration must fail validation: ' + overrides.join(', '))
  }
  console.log('PASS promtool, configurable values and rejection of invalid limits')
}
const drill = process.argv.includes('--failure-drill')
if (drill) assert(isTest, '--failure-drill only runs in gls-management-platform-test; never stop development services')
if (!process.argv.includes('--runtime') && !drill) {
  console.log('Runtime NOT RUN. Use --runtime for real samples; --config-check for promtool.')
  process.exit(0)
}
const baseUrl = 'http://127.0.0.1:' + collector.ports[0].published
async function api(path) {
  const response = await fetch(baseUrl + path, { signal: AbortSignal.timeout(10_000) })
  assert(response.ok, 'Prometheus API status ' + response.status)
  const payload = await response.json()
  assert.equal(payload.status, 'success')
  return payload.data
}
async function query(expression) {
  return (await api('/api/v1/query?query=' + encodeURIComponent(expression))).result
}
async function until(description, predicate, timeout = 150_000) {
  const end = Date.now() + timeout
  let lastError
  do {
    try { if (await predicate()) { console.log('PASS ' + description); return } } catch (error) { lastError = error }
    await new Promise(resolve => setTimeout(resolve, 2000))
  } while (Date.now() < end)
  throw new Error('Timed out: ' + description, { cause: lastError })
}
await until('eight services collected (up=1)', async () => {
  const result = await query('up{job="ltft-services"}')
  return result.length === 8 && result.every(sample => sample.value[1] === '1')
})
const discovered = (await api('/api/v1/targets?state=active')).activeTargets
for (const target of targets) {
  const match = discovered.filter(item => item.labels.job === 'ltft-services' && item.labels.service === target.name)
  assert.equal(match.length, 1, 'Exactly one target for ' + target.name)
  assert.equal(match[0].scrapeUrl, `http://${target.name}:${target.port}/actuator/prometheus`)
  const samples = await query(`jvm_memory_used_bytes{job="ltft-services",service="${target.name}"}`)
  assert(samples.length > 0, 'Actual JVM samples missing for ' + target.name)
}
await until('at least two retained samples per service', async () => {
  const samples = await query('count_over_time(up{job="ltft-services"}[5m])')
  return samples.length === 8 && samples.every(sample => Number(sample.value[1]) >= 2)
})
if (drill) {
  try {
    docker('stop', 'pickup-service')
    await until('unavailable Pickup remains visible as up=0', async () => {
      const result = await query('up{job="ltft-services",service="pickup-service"}')
      return result.length === 1 && result[0].value[1] === '0'
    })
  } finally {
    docker('start', 'pickup-service')
  }
  await until('Pickup recovered to up=1', async () => {
    const result = await query('up{job="ltft-services",service="pickup-service"}')
    return result.length === 1 && result[0].value[1] === '1'
  })
  let resumedAt
  try {
    docker('stop', 'prometheus')
    const response = await fetch('http://127.0.0.1:8090/readyz', { signal: AbortSignal.timeout(10_000) })
    assert.equal(response.status, 200, 'Gateway must stay ready without Prometheus')
    for (const target of targets) {
      const path = '/actuator/health'
      const raw = docker('exec', '-T', 'api-gateway', 'timeout', '15', 'bash', '-c',
        `exec 3<>/dev/tcp/${target.name}/${target.port}; printf 'GET ${path} HTTP/1.0\r\nHost: ${target.name}\r\nConnection: close\r\n\r\n' >&3; cat <&3`)
      assert.match(raw, /^HTTP\/1\.[01] 200/, target.name + ' must remain healthy without Prometheus')
    }
    console.log('PASS Gateway and eight services remain healthy without Prometheus')
  } finally {
    resumedAt = Math.floor(Date.now() / 1000)
    docker('start', 'prometheus')
  }
  await until('collection recovered after collector restart', async () => {
    const samples = await query('up{job="ltft-services"}')
    const timestamps = await query('timestamp(up{job="ltft-services"})')
    return samples.length === 8 && samples.every(sample => sample.value[1] === '1')
      && timestamps.length === 8 && timestamps.every(sample => Number(sample.value[1]) >= resumedAt)
  })
}
console.log('PASS Prometheus real metrics and retained history')
