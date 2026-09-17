// Static by default; --runtime uses existing credentials without displaying them.
// --restart-check creates and removes only a test dashboard in the isolated test project.
import assert from 'node:assert/strict'
import { execFileSync } from 'node:child_process'
import { readFileSync } from 'node:fs'
import { fileURLToPath } from 'node:url'

const root = fileURLToPath(new URL('../', import.meta.url))
const compose = process.env.COMPOSE_FILE ? ['compose'] : ['compose', '-f', 'compose.yaml', '-f', 'compose.dev.yaml']
function docker(...args) {
  return execFileSync('docker', [...compose, '--profile', 'observability', ...args], {
    cwd: root, encoding: 'utf8', timeout: 60_000, maxBuffer: 8 * 1024 * 1024, stdio: ['ignore', 'pipe', 'pipe'],
  })
}
const config = JSON.parse(docker('config', '--format', 'json'))
const service = config.services.grafana
assert.match(service.image, /^grafana\/grafana:\d+\.\d+\.\d+$/)
assert.deepEqual(service.profiles, ['monitoring', 'observability'])
assert.equal(service.ports.length, 1)
assert.equal(service.ports[0].host_ip, '127.0.0.1')
assert.equal(service.ports[0].target, 3000)
assert(Number(service.cpus) > 0 && service.mem_limit > 0)
assert(service.read_only && service.cap_drop.includes('ALL'))
assert(!service.depends_on, 'Grafana should start independently of Prometheus health')
assert.equal(service.environment.GF_AUTH_ANONYMOUS_ENABLED, 'false')
assert.equal(service.environment.GF_USERS_ALLOW_SIGN_UP, 'false')
for (const variable of ['GF_SECURITY_ADMIN_PASSWORD', 'GF_SECURITY_SECRET_KEY']) {
  assert(!(variable in service.environment), 'No inline Grafana credentials')
  assert(service.environment[variable + '__FILE'].startsWith('/run/secrets/'))
}
assert.equal(service.secrets.length, 2)
for (const secret of service.secrets) {
  const path = config.secrets[secret.source].file
  assert(path.replaceAll('\\', '/').includes('/.secrets/'))
  execFileSync('git', ['check-ignore', '--quiet', path], { cwd: root, stdio: 'pipe' })
  const tracked = execFileSync('git', ['ls-files', '--', path], { cwd: root, encoding: 'utf8' })
  assert.equal(tracked.trim(), '', 'Credential file must not be tracked')
}
const dataVolume = service.volumes.find(v => v.target === '/var/lib/grafana')
assert.equal(dataVolume.type, 'volume', 'Grafana database must persist across stops')
assert.equal(dataVolume.source, config.name === 'gls-management-platform-test' ? 'grafana-test-data' : 'grafana-data')
for (const [name, item] of Object.entries(config.services)) {
  assert(!Object.keys(item.depends_on ?? {}).includes('grafana'), name + ' must not depend on Grafana')
}
function read(relative) { return readFileSync(new URL('../' + relative, import.meta.url), 'utf8') }
const datasource = read('infra/grafana/provisioning/datasources/prometheus.yml')
assert.match(read('.dockerignore'), /^\.secrets\/?$/m, 'Never send credentials in Docker build contexts')
assert.equal((datasource.match(/uid: ltft-prometheus/g) ?? []).length, 1)
assert.match(datasource, /url: http:\/\/prometheus:9090/)
assert.match(datasource, /access: proxy/)
assert.match(datasource, /isDefault: true/)
assert.match(datasource, /editable: false/)
const provider = read('infra/grafana/provisioning/dashboards/default.yml')
assert.match(provider, /allowUiUpdates: false/)
assert.match(provider, /path: \/etc\/grafana\/dashboards/)
for (const path of ['/etc/grafana/provisioning', '/etc/grafana/dashboards']) {
  assert(service.volumes.some(v => v.target === path && v.read_only), 'Provisioning must be read-only')
}
const dashboard = JSON.parse(read('infra/grafana/dashboards/ltft-overview.json'))
assert.equal(dashboard.uid, 'ltft-overview')
assert.equal(new Set(dashboard.panels.map(p => p.id)).size, dashboard.panels.length)
assert(dashboard.panels.length >= 6)
for (const panel of dashboard.panels) {
  assert.equal(panel.datasource.uid, 'ltft-prometheus')
  for (const target of panel.targets) assert(target.expr.includes('job="ltft-services"'))
}
console.log('PASS Grafana configuration: provisioning, dashboard, secret mounts, loopback and persistent volume')

if (process.argv.includes('--queries')) {
  const prometheus = 'http://127.0.0.1:' + config.services.prometheus.ports[0].published
  for (const panel of dashboard.panels) {
    for (const target of panel.targets) {
      const expr = target.expr.replaceAll('$service', '.*').replaceAll('$__rate_interval', '5m').replaceAll('$__range', '1h')
      const response = await fetch(prometheus + '/api/v1/query?query=' + encodeURIComponent(expr), { signal: AbortSignal.timeout(10_000) })
      assert(response.ok, 'PromQL rejected for panel ' + panel.title)
      assert.equal((await response.json()).status, 'success', panel.title)
    }
  }
  console.log('PASS all dashboard PromQL queries accepted by the running Prometheus')
}

const restart = process.argv.includes('--restart-check')
if (restart) assert.equal(config.name, 'gls-management-platform-test', 'Restart/persistence test is restricted to the isolated test project')
if (!process.argv.includes('--runtime') && !restart) {
  console.log('Runtime NOT RUN. Use --runtime after starting Grafana.')
  process.exit(0)
}
const base = 'http://127.0.0.1:' + service.ports[0].published
const password = readFileSync(config.secrets.grafana_admin_password.file, 'utf8').trim()
const authorization = 'Basic ' + Buffer.from(service.environment.GF_SECURITY_ADMIN_USER + ':' + password).toString('base64')
async function api(path, init = {}) {
  const response = await fetch(base + path, { ...init, headers: { Authorization: authorization, 'Content-Type': 'application/json' }, signal: AbortSignal.timeout(15_000) })
  assert(response.ok, `Grafana ${path.split('?')[0]} returned HTTP ${response.status} (credentials never printed)`)
  return response.json()
}
async function waitForReady() {
  const deadline = Date.now() + 120_000
  do {
    try { if ((await api('/api/health')).database === 'ok') return } catch { /* Wait for startup without printing credentials. */ }
    await new Promise(resolve => setTimeout(resolve, 2000))
  } while (Date.now() < deadline)
  throw new Error('Grafana did not become ready')
}
await waitForReady()
const anonymous = await fetch(base + '/api/datasources', { signal: AbortSignal.timeout(10_000) })
assert.equal(anonymous.status, 401, 'Anonymous data source access must be denied')
const sources = await api('/api/datasources')
assert.equal(sources.filter(s => s.uid === 'ltft-prometheus').length, 1)
const provisioned = sources.find(s => s.uid === 'ltft-prometheus')
assert.equal(provisioned.url, 'http://prometheus:9090')
assert(provisioned.isDefault)
const loaded = await api('/api/dashboards/uid/ltft-overview')
assert(loaded.meta.provisioned)
assert.equal(loaded.dashboard.panels.length, dashboard.panels.length)
for (const panel of dashboard.panels) {
  const actual = loaded.dashboard.panels.find(item => item.id === panel.id)
  assert(actual, 'Provisioned panel missing: ' + panel.title)
  assert.deepEqual(actual.targets.map(target => target.expr), panel.targets.map(target => target.expr),
    'Grafana still has an older query for ' + panel.title)
  assert.equal(actual.fieldConfig.defaults.noValue, 'Sem dados')
}
const query = await api('/api/datasources/proxy/uid/ltft-prometheus/api/v1/query?query=' + encodeURIComponent('up{job="ltft-services"}'))
assert.equal(query.status, 'success')
assert.equal(query.data.result.length, 8)
assert(query.data.result.every(sample => sample.value[1] === '1'))
console.log('PASS Grafana authentication, provisioned datasource/dashboard and eight services queried through Grafana')
if (restart) {
  const uid = 'ltft-persistence-test-' + Date.now()
  let created = false
  try {
    await api('/api/dashboards/db', { method: 'POST', body: JSON.stringify({ dashboard: { uid, title: uid, schemaVersion: 39, panels: [], tags: ['test-only'] }, overwrite: false }) })
    created = true
    const before = await api('/api/dashboards/uid/' + uid)
    // Force recreation is stronger than a process restart: no container writable layer survives.
    docker('up', '-d', '--no-deps', '--force-recreate', 'grafana')
    await waitForReady()
    const after = await api('/api/dashboards/uid/' + uid)
    assert.equal(after.dashboard.id, before.dashboard.id)
    assert.equal(after.dashboard.uid, uid)
    assert.equal((await api('/api/datasources')).filter(s => s.uid === 'ltft-prometheus').length, 1)
    assert((await api('/api/dashboards/uid/ltft-overview')).meta.provisioned)
    console.log('PASS saved dashboard and login persisted across Grafana recreation; provisioning not duplicated')
  } finally {
    if (created) await api('/api/dashboards/uid/' + uid, { method: 'DELETE' })
  }
}
