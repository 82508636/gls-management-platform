// Reuses the existing security suite; credentials remain in the child environment.
import { execFileSync, spawnSync } from 'node:child_process'
import { existsSync } from 'node:fs'
import { delimiter, join } from 'node:path'
import { fileURLToPath } from 'node:url'
import { assertTestIsolation } from './assert-test-isolation.mjs'

const root = fileURLToPath(new URL('../', import.meta.url))
const gatewayOnly = process.argv.includes('--gateway-only')
const browserOnly = process.argv.includes('--browser-only')
const known = new Set(['--gateway-only', '--browser-only', '--help'])
if (gatewayOnly && browserOnly) throw new Error('Choose --gateway-only or --browser-only, not both')
if (process.argv.slice(2).some(arg => !known.has(arg))) throw new Error('Unknown argument; use --help')
if (process.argv.includes('--help')) {
  console.log('node scripts/test-local-platform.mjs [--gateway-only | --browser-only]')
  console.log('Tests only the verified isolated compose.test.yaml environment.')
  console.log('Does not start, rebuild or delete infrastructure. Full mode requires frontend + Playwright.')
  process.exit(0)
}
assertTestIsolation()
const compose = ['compose', '-f', 'compose.yaml', '-f', 'compose.test.yaml']
const config = JSON.parse(execFileSync('docker', [...compose, 'config', '--format', 'json'], {
  cwd: root, encoding: 'utf8', stdio: ['ignore', 'pipe', 'pipe'], timeout: 30000,
}))
const keycloak = config.services.keycloak.environment
const env = {
  ...process.env,
  KEYCLOAK_ADMIN: process.env.KEYCLOAK_ADMIN ?? keycloak.KC_BOOTSTRAP_ADMIN_USERNAME,
  KEYCLOAK_ADMIN_PASSWORD: process.env.KEYCLOAK_ADMIN_PASSWORD ?? keycloak.KC_BOOTSTRAP_ADMIN_PASSWORD,
  E2E_GATEWAY_ONLY: String(gatewayOnly),
  E2E_BROWSER_ONLY: String(browserOnly),
  E2E_CORRELATION_LOGS: 'true',
  COMPOSE_FILE: [join(root,'compose.yaml'),join(root,'compose.test.yaml')].join(delimiter),
}
// Optional local test dependency, deliberately outside tracked application dependencies.
const localModules = join(root, 'work', 'e2e-runtime', 'node_modules')
if (existsSync(localModules)) env.NODE_PATH = [localModules, env.NODE_PATH].filter(Boolean).join(delimiter)
if (!env.PLAYWRIGHT_EXECUTABLE_PATH && process.platform === 'win32') {
  const chrome = join(process.env.ProgramFiles ?? 'C:/Program Files', 'Google', 'Chrome', 'Application', 'chrome.exe')
  if (existsSync(chrome)) env.PLAYWRIGHT_EXECUTABLE_PATH = chrome
}
for (const url of [
  (env.GATEWAY_BASE_URL ?? 'http://localhost:8090') + '/readyz',
  ...(!gatewayOnly ? [env.E2E_APP_URL ?? 'http://localhost:5173'] : []),
]) {
  const response = await fetch(url, { signal: AbortSignal.timeout(10000) })
  if (!response.ok) throw new Error('Required local endpoint unavailable: ' + url)
}
const result = spawnSync(process.execPath, ['scripts/security-e2e.mjs'], { cwd: root, env, stdio: 'inherit' })
if (result.error) throw result.error
process.exit(result.status ?? 1)
