import assert from 'node:assert/strict'

export const dependencyOutcomes = Object.freeze({
  ltft_jml_requests: ['allowed', 'denied', 'timeout', 'error', 'cancelled'],
  ltft_vies_requests: ['valid', 'invalid', 'timeout', 'error', 'busy', 'interrupted'],
  ltft_vies_attempts: ['valid', 'invalid', 'timeout', 'error'],
})

// Direct Actuator scrape: job/service are collector-added labels, not exporter labels.
// On failure do not print a possibly sensitive unexpected label value or raw scrape.
export function validateDependencyMetrics(text, service, { requireTraffic = false } = {}) {
  const samples = []
  for (const line of text.split('\n').filter(value => /^ltft_(jml|vies)_/.test(value))) {
    const match = line.match(/^(ltft_(?:jml_requests|vies_requests|vies_attempts))_seconds_(count|sum|max)\{([^}]*)\}\s+([^\s]+)\s*$/)
    assert(match, service + ': unexpected dependency metric format/family')
    const [, family, measure, labels, rawValue] = match
    const entries = [...labels.matchAll(/([a-zA-Z_][a-zA-Z0-9_]*)="((?:\\.|[^"\\])*)"/g)]
    assert(entries.length === 2 && new Set(entries.map(entry => entry[1])).size === 2,
      service + ': unexpected dependency label count')
    assert(labels.replace(/([a-zA-Z_][a-zA-Z0-9_]*)="((?:\\.|[^"\\])*)"/g, '').replace(/[\s,]/g, '') === '',
      service + ': malformed dependency labels')
    const tags = Object.fromEntries(entries.map(entry => [entry[1], entry[2]]))
    assert(tags.application === service && dependencyOutcomes[family].includes(tags.outcome),
      service + ': labels must be application and a fixed outcome only')
    const value = Number(rawValue)
    assert(Number.isFinite(value) && value >= 0, service + ': dependency value must be finite and nonnegative')
    samples.push({ family, measure, outcome: tags.outcome, value })
  }
  const expected = service === 'identity-service' ? [] : ['ltft_jml_requests']
  if (service === 'customer-service') expected.push('ltft_vies_requests', 'ltft_vies_attempts')
  assert(samples.every(sample => expected.includes(sample.family)), service + ': unexpected dependency owner')
  for (const family of expected) {
    for (const outcome of dependencyOutcomes[family]) {
      for (const measure of ['count', 'sum']) {
        assert(samples.filter(sample => sample.family === family && sample.outcome === outcome && sample.measure === measure).length === 1,
          service + ': missing or duplicated dependency timer outcome')
      }
    }
  }
  if (requireTraffic) {
    const count = (family, outcome) => samples.filter(sample => sample.family === family && sample.measure === 'count'
      && (!outcome || sample.outcome === outcome)).reduce((sum, sample) => sum + sample.value, 0)
    if (['api-gateway', 'customer-service'].includes(service))
      assert(count('ltft_jml_requests', 'allowed') > 0, service + ': run the authenticated gateway E2E first')
    if (service === 'customer-service') {
      assert(count('ltft_vies_requests') > 0 && count('ltft_vies_attempts') > 0,
        'customer-service: expected a VIES request/attempt after gateway E2E; external success not required')
    }
  }
  return samples
}
