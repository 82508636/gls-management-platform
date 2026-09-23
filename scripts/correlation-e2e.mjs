import { randomUUID } from 'node:crypto'
import { execFileSync } from 'node:child_process'

// Uses the existing authenticated gateway E2E session. GET only; no accounts/data created here.
export async function verifyCorrelation({ gatewayUrl, token, secrets = [] }) {
  const since = new Date(Date.now() - 1000).toISOString()
  const ids = Array.from({ length: 3 }, () => randomUUID())
  const sentinel = `private-diagnostic-${randomUUID()}`
  await Promise.all(ids.map(async id => {
    const response = await fetch(`${gatewayUrl}/api/customers?page=0&size=1&diagnostic=${sentinel}`, {
      headers: { Authorization: `Bearer ${token}`, 'X-Correlation-ID': id, 'X-Diagnostic-Private': sentinel },
      signal: AbortSignal.timeout(20_000),
    })
    const identifierMatches = response.headers.get('x-correlation-id') === id
    if (response.status !== 200 || !identifierMatches)
      throw new Error(`Correlation E2E: HTTP ${response.status}; identifierMatches=${identifierMatches}`)
    await response.arrayBuffer()
  }))
  const errorId = randomUUID()
  const invalid = await fetch(`${gatewayUrl}/api/customers/not-a-uuid`, {
    headers: { Authorization: `Bearer ${token}`, 'X-Correlation-ID': errorId },
    signal: AbortSignal.timeout(20_000),
  })
  const errorBody = await invalid.json()
  if (invalid.status < 400 || invalid.headers.get('x-correlation-id') !== errorId || errorBody.traceId !== errorId)
    throw new Error('Correlation E2E: backend error must preserve the diagnostic reference')
  const compose = process.env.COMPOSE_FILE ? ['compose'] : ['compose', '-f', 'compose.yaml', '-f', 'compose.dev.yaml']
  const services = ['api-gateway', 'identity-service', 'customer-service']
  let complete = false
  for (let attempt = 0; attempt < 8; attempt++) {
    let logs
    try {
      logs = services.map(service => execFileSync('docker', [...compose, 'logs', '--no-color', '--since', since, service],
        { encoding: 'utf8', stdio: ['ignore', 'pipe', 'pipe'], timeout: 10_000, maxBuffer: 8 * 1024 * 1024 }))
    } catch { throw new Error('Correlation E2E: Docker logs unavailable; no runtime verification possible') }
    // Never print captured logs/credentials on failure.
    for (const log of logs) {
      if ([sentinel, token, ...secrets].filter(Boolean).some(secret => log.includes(secret)))
        throw new Error('Correlation E2E: sensitive sentinel detected in logs (content suppressed)')
      for (const line of log.split('\n')) {
        if (ids.filter(id => line.includes(id)).length > 1)
          throw new Error('Correlation E2E: mixed request identifiers in one log event')
      }
    }
    complete = logs.every(log => ids.every(id => log.includes(`traceId=${id}`)))
    if (complete) break
    await new Promise(resolve => setTimeout(resolve, 500))
  }
  if (!complete) throw new Error('Correlation E2E: identifiers missing at Gateway, JML or Customer; rebuild services')
  console.log('PASS correlated authenticated concurrent requests across Gateway/JML/Customer, error reference and sensitive-data sentinels')
}
