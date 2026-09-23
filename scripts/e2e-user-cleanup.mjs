// Delete only IDs created by this run and an exact-match JML username.
export async function cleanupTemporaryUsers({ keycloakUrl, realm, username, userIds, headers, fetchImpl = fetch }) {
  const base = `${keycloakUrl}/admin/realms/${realm}/users`
  const response = await fetchImpl(`${base}?username=${encodeURIComponent(username)}&exact=true`, { headers, signal: AbortSignal.timeout(15000) })
  if (!response.ok) throw new Error(`E2E cleanup lookup HTTP ${response.status}`)
  const users = await response.json()
  const ids = new Set([...userIds, ...users.filter(user => user.username === username).map(user => user.id)])
  const results = await Promise.allSettled([...ids].map(async id => {
    const deleted = await fetchImpl(`${base}/${encodeURIComponent(id)}`, { method: 'DELETE', headers, signal: AbortSignal.timeout(15000) })
    if (!deleted.ok && deleted.status !== 404) throw new Error(`E2E cleanup HTTP ${deleted.status}`)
  }))
  if (results.some(result => result.status === 'rejected')) throw new Error('Não foi possível remover todos os utilizadores desta execução E2E.')
}
