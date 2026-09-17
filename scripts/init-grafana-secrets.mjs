import { randomBytes } from 'node:crypto'
import { existsSync, lstatSync, mkdirSync, readFileSync, writeFileSync } from 'node:fs'
import { join, resolve } from 'node:path'
import { fileURLToPath } from 'node:url'

export function initGrafanaSecrets(directory, test = false) {
  if (existsSync(directory) && (!lstatSync(directory).isDirectory() || lstatSync(directory).isSymbolicLink())) {
    throw new Error('Secret directory must be a real directory, not a symbolic link.')
  }
  mkdirSync(directory, { recursive: true, mode: 0o700 })
  const prefix = test ? 'grafana-test-' : 'grafana-'
  const paths = ['admin-password', 'secret-key'].map(name => join(directory, prefix + name))
  const present = paths.map(path => existsSync(path))
  if (present.some(Boolean) && !present.every(Boolean)) {
    throw new Error('Incomplete Grafana secrets: restore the missing file from backup; no automatic rotation was performed.')
  }
  for (const path of paths) {
    if (existsSync(path)) {
      if (!lstatSync(path).isFile() || lstatSync(path).isSymbolicLink() || readFileSync(path, 'utf8').trim().length < 32) {
        throw new Error('Existing Grafana secret is invalid; preserved without modification.')
      }
    }
  }
  if (present.every(Boolean)) return { created: false, paths }
  // Directory is private on POSIX. Individual read-only files must be readable by
  // Grafana UID 472 through Compose's file-backed secret mounts (not encrypted storage).
  for (const path of paths) writeFileSync(path, randomBytes(32).toString('hex'), { flag: 'wx', mode: 0o444 })
  return { created: true, paths }
}

if (process.argv[1] && resolve(process.argv[1]) === fileURLToPath(import.meta.url)) {
  const result = initGrafanaSecrets(fileURLToPath(new URL('../.secrets/', import.meta.url)), process.argv.includes('--test'))
  console.log(result.created ? 'Grafana secrets created (values not displayed).' : 'Grafana secrets already exist; preserved unchanged.')
  console.log('Local administrator: ltft-admin. Password file: ' + result.paths[0])
  console.log('These are bootstrap credentials. Never delete these files to reset an existing Grafana database.')
}
