/** Exercise rate limiting without saturating the gateway's independent bulkhead. */
export async function verifyRateLimit(read, {batchSize = 8, maxBatches = 40} = {}) {
  if (!Number.isInteger(batchSize) || batchSize < 1 || batchSize > 12 ||
      !Number.isInteger(maxBatches) || maxBatches < 1) {
    throw new Error('Parâmetros inválidos para o teste do rate limiting.')
  }

  const counts = {}
  for (let batch = 0; batch < maxBatches; batch += 1) {
    const responses = await Promise.all(Array.from({length: batchSize}, () => read()))
    const statuses = responses.map(response => response.status)
    await Promise.all(responses.map(response => response.arrayBuffer()))
    for (const status of statuses) counts[status] = (counts[status] ?? 0) + 1
    if (statuses.some(status => status !== 200 && status !== 429)) {
      throw new Error(`O teste do rate limiting recebeu estados inesperados: ${JSON.stringify(counts)}`)
    }
    if (counts[200] && counts[429]) return counts
  }
  throw new Error(`O teste não observou pedidos aceites e limitados: ${JSON.stringify(counts)}`)
}
