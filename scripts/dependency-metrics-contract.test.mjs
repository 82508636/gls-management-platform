import { test } from 'node:test'
import assert from 'node:assert/strict'
import { dependencyOutcomes, validateDependencyMetrics } from './dependency-metrics-contract.mjs'

function fixture(service, counts = {}) {
  const families = service === 'identity-service' ? [] : ['ltft_jml_requests']
  if (service === 'customer-service') families.push('ltft_vies_requests', 'ltft_vies_attempts')
  return families.flatMap(family => dependencyOutcomes[family].flatMap(outcome => ['count', 'sum', 'max']
    .map(measure => `${family}_seconds_${measure}{application="${service}",outcome="${outcome}"} ${counts[family + '.' + outcome] ?? 0}`))).join('\n')
}

test('cold startup has bounded zero timers, not fake traffic; identity does not recursively query JML', () => {
  validateDependencyMetrics(fixture('customer-service'), 'customer-service')
  validateDependencyMetrics('', 'identity-service')
  assert.throws(() => validateDependencyMetrics(fixture('customer-service'), 'customer-service', { requireTraffic: true }))
  assert.throws(() => validateDependencyMetrics('', 'api-gateway'))
})

test('warm runtime accepts technical VIES failures and fiscal negatives without requiring provider success', () => {
  for (const outcome of ['invalid', 'error', 'timeout']) {
    const scrape = fixture('customer-service', { 'ltft_jml_requests.allowed': 2,
      ['ltft_vies_requests.' + outcome]: 1, ['ltft_vies_attempts.' + outcome]: 1 })
    validateDependencyMetrics(scrape, 'customer-service', { requireTraffic: true })
  }
})

test('rejects sensitive/unbounded tags, unknown owners/outcomes, duplicates and invalid samples', () => {
  const good = fixture('api-gateway')
  for (const bad of [
    good.replace('outcome="allowed"', 'outcome="PRIVATE-VAT"'),
    good.replace('outcome="allowed"', 'outcome="allowed",traceId="PRIVATE-ID"'),
    good.replace('outcome="allowed"', 'vatNumber="PRIVATE-VAT"'),
    good.replace('} 0', '} NaN'),
    good + '\n' + good.split('\n')[0],
  ]) assert.throws(() => validateDependencyMetrics(bad, 'api-gateway'))
  assert.throws(() => validateDependencyMetrics(fixture('customer-service'), 'identity-service'))
})
