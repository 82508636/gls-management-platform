import { test } from 'node:test'
import assert from 'node:assert/strict'
import { verifyReferenceCache } from './reference-cache-e2e.mjs'

function reader(entries) {
  let index = 0
  return async () => {
    assert(index < entries.length, 'No retries may hide a failed cache assertion')
    const [state, body] = entries[index++]
    return new Response(body, { headers: { 'X-Platform-Cache': state } })
  }
}
test('primes an expired cache immediately before checking HIT', async () => {
  await verifyReferenceCache(reader([['MISS', '[]'], ['HIT', '[]']]))
})
test('does not accept a repeated cache miss', async () => {
  await assert.rejects(verifyReferenceCache(reader([['MISS', '[]'], ['MISS', '[]']])), /HIT/)
})
test('checks cached content, not only the header', async () => {
  await assert.rejects(verifyReferenceCache(reader([['MISS', '[]'], ['HIT', '[1]']])), /difere/)
})
