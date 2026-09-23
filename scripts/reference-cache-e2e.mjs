// Keep the two reads adjacent: unrelated route/VIES checks can exceed the cache TTL.
export async function verifyReferenceCache(readReference) {
  const first = await readReference()
  const original = await first.text()
  const second = await readReference()
  const cached = await second.text()
  if (second.headers.get('x-platform-cache') !== 'HIT') {
    throw new Error('A cache de referências não devolveu HIT em dois pedidos consecutivos.')
  }
  if (cached !== original) throw new Error('A resposta em cache difere da resposta original.')
}
