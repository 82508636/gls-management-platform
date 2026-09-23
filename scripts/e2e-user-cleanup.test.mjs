import { test } from 'node:test'
import assert from 'node:assert/strict'
import { cleanupTemporaryUsers } from './e2e-user-cleanup.mjs'
const options = { keycloakUrl: 'http://keycloak', realm: 'ltft', username: 'e2e-jml-this-run', userIds: ['created'], headers: { Authorization: 'Bearer test-only' } }
test('exact query, deduplication, scoped deletion and existing missing user', async () => {
  const deleted = []
  await cleanupTemporaryUsers({ ...options, fetchImpl: async (url, request) => {
    assert.equal(request.headers, options.headers)
    if (request.method !== 'DELETE') {
      assert.equal(new URL(url).searchParams.get('exact'), 'true')
      assert.equal(new URL(url).searchParams.get('username'), options.username)
      return { ok: true, json: async () => [
        { id: 'jml', username: options.username },
        { id: 'created', username: options.username },
        { id: 'unrelated', username: 'e2e-jml-previous-run' },
      ] }
    }
    deleted.push(url.split('/').pop())
    return { ok: false, status: 404 }
  } })
  assert.deepEqual(deleted.sort(), ['created', 'jml'])
})
test('failed lookup is reported and never proceeds to deletion', async () => {
  let calls = 0
  await assert.rejects(cleanupTemporaryUsers({ ...options, fetchImpl: async () => {
    calls++; return { ok: false, status: 401 }
  } }), /lookup HTTP 401/)
  assert.equal(calls, 1)
})
test('failed deletion is reported after attempting remaining owned users', async () => {
  const deleted = []
  await assert.rejects(cleanupTemporaryUsers({ ...options, userIds: ['one', 'two'], fetchImpl: async (url, request) => {
    if (request.method !== 'DELETE') return { ok: true, json: async () => [] }
    deleted.push(url.split('/').pop())
    return { ok: deleted.length > 1, status: 403 }
  } }), /remover todos/)
  assert.deepEqual(deleted, ['one', 'two'])
})
