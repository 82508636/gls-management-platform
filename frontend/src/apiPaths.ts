// Temporary compatibility adapter: callers may still use legacy paths while
// all browser requests use an explicit service prefix at the gateway.
export function serviceApiUrl(input: string, apiBase: string, origin: string): string {
  const url = new URL(input, origin)
  const base = new URL(apiBase, origin)
  const prefix = base.pathname.replace(/\/$/, '')
  if (url.origin !== base.origin || !url.pathname.startsWith(`${prefix}/`)) return input
  const path = url.pathname.slice(prefix.length)
  const groups: [string, RegExp][] = [
    ['shipment-service', /^\/customers\/[^/]+\/services\/?$/],
    ['customer-service', /^\/(customers|recipients|vat-validations)(?:\/|$)/],
    ['shipment-service', /^\/shipments(?:\/|$)/],
    ['pickup-service', /^\/pickup-points(?:\/|$)/],
    ['workforce-service', /^\/(collaborators|reference-data)(?:\/|$)/],
    ['identity-service', /^\/admin\/users(?:\/|$)/],
    ['supplier-service', /^\/suppliers(?:\/|$)/],
    ['catalog-service', /^\/(operational-services|service-groups|additional-fees)(?:\/|$)|^\/billing\/zones(?:\/|$)/],
    ['pricing-service', /^\/pricing(?:\/|$)/],
  ]
  const service = groups.find(([, pattern]) => pattern.test(path))?.[0]
  if (!service) return input
  url.pathname = `${prefix}/${service}${path}`
  return url.toString()
}
