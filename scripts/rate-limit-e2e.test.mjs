import {test} from 'node:test'
import assert from 'node:assert/strict'
import {verifyRateLimit} from './rate-limit-e2e.mjs'

function reader(statuses) {
  let next = 0
  return async () => new Response(null, {status: statuses[next++] ?? 200})
}

test('requires both successful and rate-limited requests', async () => {
  assert.deepEqual(await verifyRateLimit(reader([200, 200, 429, 429]), {batchSize: 2, maxBatches: 2}),
    {200: 2, 429: 2})
  await assert.rejects(verifyRateLimit(reader([200, 200]), {batchSize: 2, maxBatches: 1}), /não observou/)
  await assert.rejects(verifyRateLimit(reader([429, 429]), {batchSize: 2, maxBatches: 1}), /não observou/)
})

test('does not mistake service unavailability for rate limiting', async () => {
  await assert.rejects(verifyRateLimit(reader([200, 503, 429]), {batchSize: 3, maxBatches: 1}), /503/)
})

test('limits concurrency and drains every response', async () => {
  let active = 0, maximum = 0, calls = 0, drained = 0
  await verifyRateLimit(async () => {
    active += 1
    maximum = Math.max(maximum, active)
    const status = calls++ < 8 ? 200 : 429
    await new Promise(resolve => setImmediate(resolve))
    active -= 1
    return {status, arrayBuffer: async () => { drained += 1 }}
  }, {batchSize: 8, maxBatches: 3})
  assert.equal(maximum, 8)
  assert.equal(drained, 16)
  await assert.rejects(verifyRateLimit(reader([]), {batchSize: 13}), /Parâmetros inválidos/)
})
