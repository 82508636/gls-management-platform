import { test } from 'node:test'
import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'

const dashboard = JSON.parse(readFileSync(new URL('../infra/grafana/dashboards/ltft-overview.json', import.meta.url)))
const panel = id => dashboard.panels.find(item => item.id === id)
const expr = id => panel(id).targets[0].expr

test('one stable dashboard, service/time filters and non-overlapping panels', () => {
  assert.equal(dashboard.uid, 'ltft-overview')
  assert.equal(new Set(dashboard.panels.map(item => item.id)).size, dashboard.panels.length)
  const filter = dashboard.templating.list.find(item => item.name === 'service')
  assert(filter.multi && filter.includeAll)
  assert(dashboard.time.from && dashboard.time.to)
  for (const [index, current] of dashboard.panels.entries()) {
    assert.equal(current.datasource.uid, 'ltft-prometheus')
    assert(current.targets.every(target => target.expr.includes('service=~"$service"')))
    for (const other of dashboard.panels.slice(index + 1)) {
      const a = current.gridPos, b = other.gridPos
      assert(a.x + a.w <= b.x || b.x + b.w <= a.x || a.y + a.h <= b.y || b.y + b.h <= a.y,
        'Panels overlap: ' + current.title + ' / ' + other.title)
    }
  }
})

test('absence never becomes an unlabelled zero; gaps are not joined', () => {
  for (const current of dashboard.panels) {
    assert.equal(current.fieldConfig.defaults.noValue, 'Sem dados')
    if (current.type === 'timeseries') assert.equal(current.fieldConfig.defaults.custom.spanNulls, false)
    assert(current.targets.every(target => !/or\s+vector\(0\)/.test(target.expr)))
  }
  assert(panel(1).targets[0].instant)
  const mapping = panel(1).fieldConfig.defaults.mappings[0].options
  assert.notEqual(mapping['0'].text, 'Sem dados')
})

test('API volume respects selected period and counters use rates before aggregation', () => {
  assert.match(expr(9), /sum by \(service\) \(increase\(.+\[\$__range\]\)\)/)
  assert.match(expr(4), /sum by \(service\) \(rate\(/)
  for (const id of [4, 5, 7, 9, 10, 11, 14, 15]) assert(expr(id).includes('uri=~"/api/.*"'))
})

test('5xx and 4xx percentages require observed traffic and use a labelled zero baseline', () => {
  for (const id of [7, 14]) {
    assert.equal(panel(id).fieldConfig.defaults.unit, 'percent')
    assert(expr(id).includes('or on (service) (0 *'))
    assert(expr(id).includes('> 0'))
  }
  assert(expr(7).includes('status=~"5.."'))
  assert(expr(14).includes('status=~"4.."'))
})

test('p95/p99 use histogram buckets preserving le/service, and expose upper-bound limitations', () => {
  for (const [id, quantile] of [[10, 0.95], [11, 0.99]]) {
    assert(expr(id).startsWith(`histogram_quantile(${quantile}, sum by (service, le) (rate(`))
    assert(expr(id).includes('and on (service)'))
    assert(panel(id).description.includes('5s'))
  }
  assert(expr(15).includes('le="+Inf"') && expr(15).includes('le="5.0"'))
})

test('pool utilisation preserves pool identity and JVM is not presented as container memory', () => {
  assert(expr(12).includes('hikaricp_connections_active') && expr(12).includes('hikaricp_connections_max'))
  assert(expr(12).includes('> 0'))
  assert(panel(12).targets[0].legendFormat.includes('{{pool}}'))
  assert(expr(13).includes('hikaricp_connections_pending'))
  assert(expr(2).includes('area="heap"'))
  assert(expr(3).includes('id="Metaspace"'))
  assert(dashboard.description.includes('não memória/CPU Docker'))
})

test('dependency stages expose mean duration without invented histogram percentiles', () => {
  assert.equal(panel(16).targets.length, 3)
  assert.equal(panel(16).fieldConfig.defaults.unit, 's')
  for (const [index, name] of ['ltft_jml_requests', 'ltft_vies_requests', 'ltft_vies_attempts'].entries()) {
    const query = panel(16).targets[index].expr
    assert(query.includes(`${name}_seconds_sum`) && query.includes(`${name}_seconds_count`))
    assert(query.includes('> 0'))
    assert(!query.includes('histogram_quantile') && !query.includes('_max'))
    assert(panel(16).targets[index].legendFormat.includes(index === 0 ? 'JML' : 'VIES'))
  }
  assert(panel(16).description.includes('não somar'))
})

test('dependency failures exclude denied and fiscal invalid outcomes with zero/no-data semantics', () => {
  const queries = panel(17).targets.map(target => target.expr)
  assert.equal(panel(17).fieldConfig.defaults.unit, 'percent')
  assert(queries[0].includes('ltft_jml_requests_seconds_count'))
  assert(queries[0].includes('outcome=~"timeout|error"'))
  assert(queries[1].includes('ltft_vies_requests_seconds_count'))
  assert(queries[1].includes('outcome=~"timeout|error|busy|interrupted"'))
  assert(queries[2].includes('ltft_vies_attempts_seconds_count'))
  for (const query of queries) {
    assert(query.includes('or on (service) (0 *'))
    assert(query.includes('> 0'))
    assert(!query.includes('denied') && !query.includes('invalid'))
  }
})

test('dependency results retain finite outcomes and separate logical validations from retries', () => {
  for (const [id, name] of [[18, 'ltft_jml_requests'], [19, 'ltft_vies_requests'], [20, 'ltft_vies_attempts']]) {
    assert(panel(id).targets[0].instant)
    assert.match(expr(id), /sum by \(service, outcome\) \(increase\(.+\[\$__range\]\)\)/)
    assert(expr(id).includes(`${name}_seconds_count`))
    assert.equal(panel(id).targets[0].legendFormat, '{{service}} · {{outcome}}')
  }
  assert(panel(20).description.includes('retries'))
  for (const current of dashboard.panels.filter(item => item.id >= 16)) {
    for (const target of current.targets) {
      assert(!/\b(nif|vat|user|user_id|username|token|password|correlationId|uri)\s*[=~]/i.test(target.expr))
    }
  }
})
