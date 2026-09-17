// Evaluate the ACTUAL versioned dashboard expressions against deterministic time series.
// Writes only a test fixture under work/, starts promtool (no business services/data changes).
import { readFileSync, mkdirSync, writeFileSync } from 'node:fs'
import { fileURLToPath } from 'node:url'
import { join } from 'node:path'
import { execFileSync } from 'node:child_process'

const root = fileURLToPath(new URL('../', import.meta.url))
const dashboard = JSON.parse(readFileSync(join(root, 'infra/grafana/dashboards/ltft-overview.json')))
const expr = (id, refId = 'A') => dashboard.panels.find(p => p.id === id).targets.find(target => target.refId === refId).expr
  .replaceAll('$service', '.*').replaceAll('$__rate_interval', '5m').replaceAll('$__range', '5m')
const labels = 'job="ltft-services",service="test",uri="/api/example"'
const count = (status, values) => ({ series: `http_server_requests_seconds_count{${labels},status="${status}"}`, values })
const sample = value => [{ labels: '{service="test"}', value }]
const assertion = (id, expected, refId = 'A') => ({ expr: expr(id, refId), eval_time: '10m', exp_samples: expected })
const dependency = (name, outcome, values, suffix = 'count') => ({
  series: `${name}_seconds_${suffix}{job="ltft-services",service="test",outcome="${outcome}"}`, values,
})
const outcomeSample = (outcome, value) => ({ labels: `{outcome="${outcome}",service="test"}`, value })
const tests = [
  { name: 'missing is not zero', input_series: [], promql_expr_test: [1, 4, 5, 7, 9, 10, 11, 12, 13, 14, 15].map(id => assertion(id, [])) },
  { name: 'observed traffic without errors is zero percent', input_series: [count('200', '0+60x10')], promql_expr_test: [assertion(7, sample(0)), assertion(14, sample(0)), assertion(4, sample(1)), assertion(9, sample(300))] },
  { name: 'no requests has volume zero but no error percentage or latency', input_series: [count('200', '60+0x10')], promql_expr_test: [assertion(9, sample(0)), assertion(7, []), assertion(14, []), assertion(5, []), assertion(10, []), assertion(11, [])] },
  { name: 'five percent server errors', input_series: [count('200', '0+57x10'), count('500', '0+3x10')], promql_expr_test: [assertion(7, sample(5)), assertion(14, sample(0))] },
  { name: 'insufficient samples do not become zero', input_series: [count('200', '_ _ _ _ _ _ _ _ _ _ 60')], promql_expr_test: [assertion(7, []), assertion(9, [])] },
  { name: 'known histogram percentiles', input_series: [count('200', '0+60x10'), ...[['0.1', 48], ['0.5', 57], ['1.0', 60], ['5.0', 60], ['+Inf', 60]].map(([le, increment]) => ({ series: `http_server_requests_seconds_bucket{${labels},le="${le}"}`, values: `0+${increment}x10` }))], promql_expr_test: [assertion(10, sample(0.5)), assertion(11, sample(0.9)), assertion(15, sample(0))] },
  { name: 'idle pool is a real zero', input_series: [
    { series: 'hikaricp_connections_active{job="ltft-services",service="test",pool="main"}', values: '0+0x10' },
    { series: 'hikaricp_connections_max{job="ltft-services",service="test",pool="main"}', values: '10+0x10' },
  ], promql_expr_test: [assertion(12, [{ labels: '{job="ltft-services",pool="main",service="test"}', value: 0 }])] },
  { name: 'unavailable is zero not missing', input_series: [{ series: 'up{job="ltft-services",service="test"}', values: '0+0x10' }], promql_expr_test: [assertion(1, [{ labels: 'up{job="ltft-services",service="test"}', value: 0 }])] },
  { name: 'missing dependency metrics are not zero', input_series: [], promql_expr_test: [
    ...[16, 17].flatMap(id => ['A', 'B', 'C'].map(ref => assertion(id, [], ref))),
    ...[18, 19, 20].map(id => assertion(id, [])),
  ] },
  { name: 'denied is a JML decision, not a technical failure', input_series: [
    dependency('ltft_jml_requests', 'denied', '0+60x10'),
  ], promql_expr_test: [assertion(17, sample(0)), assertion(18, [outcomeSample('denied', 300)]), assertion(17, [], 'B')] },
  { name: 'fiscal invalid is not VIES unavailability', input_series: [
    dependency('ltft_vies_requests', 'invalid', '0+60x10'),
    dependency('ltft_vies_attempts', 'invalid', '0+60x10'),
  ], promql_expr_test: [assertion(17, sample(0), 'B'), assertion(17, sample(0), 'C'),
    assertion(19, [outcomeSample('invalid', 300)]), assertion(20, [outcomeSample('invalid', 300)])] },
  { name: 'JML timeout does not become a VIES failure', input_series: [
    dependency('ltft_jml_requests', 'allowed', '0+30x10'),
    dependency('ltft_jml_requests', 'timeout', '0+30x10'),
    dependency('ltft_vies_requests', 'valid', '0+60x10'),
  ], promql_expr_test: [assertion(17, sample(50)), assertion(17, sample(0), 'B')] },
  { name: 'retry failures remain visible despite final success and timings are separate', input_series: [
    dependency('ltft_jml_requests', 'allowed', '0+60x10'),
    dependency('ltft_jml_requests', 'allowed', '0+12x10', 'sum'),
    dependency('ltft_vies_requests', 'valid', '0+60x10'),
    dependency('ltft_vies_requests', 'valid', '0+120x10', 'sum'),
    dependency('ltft_vies_attempts', 'valid', '0+60x10'),
    dependency('ltft_vies_attempts', 'valid', '0+12x10', 'sum'),
    dependency('ltft_vies_attempts', 'timeout', '0+60x10'),
    dependency('ltft_vies_attempts', 'timeout', '0+48x10', 'sum'),
  ], promql_expr_test: [assertion(17, sample(0), 'B'), assertion(17, sample(50), 'C'),
    assertion(19, [outcomeSample('valid', 300)]), assertion(20, [outcomeSample('timeout', 300), outcomeSample('valid', 300)]),
    assertion(16, sample(0.2)), assertion(16, sample(2), 'B'), assertion(16, sample(0.5), 'C')] },
  { name: 'busy validation has no actual provider attempt', input_series: [
    dependency('ltft_vies_requests', 'busy', '0+60x10'),
  ], promql_expr_test: [assertion(17, sample(100), 'B'), assertion(17, [], 'C'), assertion(20, [])] },
  { name: 'idle pre-registered dependency timers have counts zero but no mean or failure fraction', input_series: [
    ...['ltft_jml_requests', 'ltft_vies_requests', 'ltft_vies_attempts'].flatMap(name => [
      dependency(name, name === 'ltft_jml_requests' ? 'allowed' : 'valid', '0+0x10'),
      dependency(name, name === 'ltft_jml_requests' ? 'allowed' : 'valid', '0+0x10', 'sum'),
    ]),
  ], promql_expr_test: [
    ...[16, 17].flatMap(id => ['A', 'B', 'C'].map(ref => assertion(id, [], ref))),
    assertion(18, [outcomeSample('allowed', 0)]), assertion(19, [outcomeSample('valid', 0)]), assertion(20, [outcomeSample('valid', 0)]),
  ] },
]
const directory = join(root, 'work', 'monitoring-tests')
mkdirSync(directory, { recursive: true })
const fixture = join(directory, 'dashboard-promql.json')
writeFileSync(fixture, JSON.stringify({ rule_files: [], evaluation_interval: '1m', fuzzy_compare: true, tests: tests.map(test => ({ interval: '1m', ...test })) }, null, 2))
const compose = process.env.COMPOSE_FILE ? ['compose'] : ['compose', '-f', 'compose.yaml', '-f', 'compose.dev.yaml']
execFileSync('docker', [...compose, '--profile', 'observability', 'run', '--rm', '--no-deps',
  '-v', `${fixture}:/etc/prometheus/dashboard-tests.json:ro`, '--entrypoint', '/bin/promtool',
  'prometheus', 'test', 'rules', '/etc/prometheus/dashboard-tests.json'], { cwd: root, stdio: 'inherit', timeout: 60_000 })
