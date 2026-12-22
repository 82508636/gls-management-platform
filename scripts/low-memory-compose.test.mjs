import {test} from 'node:test'
import assert from 'node:assert/strict'
import {execFileSync} from 'node:child_process'
import {fileURLToPath} from 'node:url'

const root=fileURLToPath(new URL('../',import.meta.url))
const files=['compose.yaml','compose.dev.yaml','compose.supplier.dev.yaml','compose.supplier-empty-cutover.dev.yaml']
const passwords=['PICKUP_POSTGRES_PASSWORD','CUSTOMER_POSTGRES_PASSWORD','WORKFORCE_POSTGRES_PASSWORD','IDENTITY_POSTGRES_PASSWORD','CATALOG_POSTGRES_PASSWORD','PRICING_POSTGRES_PASSWORD','SHIPMENT_POSTGRES_PASSWORD','SUPPLIER_POSTGRES_PASSWORD','KEYCLOAK_ADMIN_PASSWORD','KEYCLOAK_JML_CLIENT_SECRET']
const env={...process.env,...Object.fromEntries(passwords.map(k=>[k,'isolated-config-check-only']))}
function config(extra=[]){
 const args=['compose',...files.flatMap(f=>['-f',f]),...extra.flatMap(f=>['-f',f]),'--profile','supplier-preparation','config','--format','json']
 return JSON.parse(execFileSync('docker',args,{cwd:root,env,encoding:'utf8',stdio:['ignore','pipe','pipe']}))
}
test('low memory overlay preserves storage, routing, ports and cutover guards',()=>{
 const normal=config(),light=config(['compose.low-memory.dev.yaml'])
 assert.equal(light.name,normal.name)
 assert.deepEqual(light.volumes,normal.volumes)
 for(const [name,base] of Object.entries(normal.services)){
  const actual=light.services[name]
  assert.ok(actual,`${name} missing`)
  for(const key of ['volumes','networks','ports','image','profiles','depends_on']) assert.deepEqual(actual[key],base[key],`${name}: ${key}`)
  const withoutJvm=e=>Object.fromEntries(Object.entries(e??{}).filter(([k])=>!['JAVA_TOOL_OPTIONS','JAVA_OPTS_KC_HEAP'].includes(k)))
  assert.deepEqual(withoutJvm(actual.environment),withoutJvm(base.environment),`${name}: environment`)
 }
 assert.equal(light.services['catalog-service'].environment.LTFT_CATALOG_FREEZE_SUPPLIER_WRITES,'true')
 assert.equal(light.services['supplier-service'].environment.LTFT_SUPPLIER_LEGACY_GUARD_ENABLED,'true')
 assert.equal(light.services['api-gateway'].environment.SUPPLIER_SERVICE_URL,'http://supplier-service:8088')
 assert.ok(light.services['supplier-service'].mem_limit<normal.services['supplier-service'].mem_limit)
})

test('maintenance topology remains test-only and does not start unrelated services',()=>{
 const testFiles=['compose.yaml','compose.test.yaml','compose.supplier-split.test.yaml','compose.supplier-empty-cutover.test.yaml','compose.low-memory.dev.yaml','compose.maintenance.test.yaml']
 const args=['compose',...testFiles.flatMap(f=>['-f',f]),'config','--format','json']
 const cfg=JSON.parse(execFileSync('docker',args,{cwd:root,env,encoding:'utf8',stdio:['ignore','pipe','pipe']}))
 assert.equal(cfg.name,'gls-management-platform-test')
 const deps=Object.keys(cfg.services['api-gateway'].depends_on).sort()
 assert.deepEqual(deps,['catalog-service','customer-service','identity-service','keycloak','redis','supplier-service'])
 for(const service of ['catalog-postgres','supplier-postgres','customer-postgres','identity-postgres']){
  assert.ok(cfg.services[service].tmpfs.some(x=>x.startsWith('/var/lib/postgresql/data')))
  assert.ok(!(cfg.services[service].volumes??[]).some(x=>x.target==='/var/lib/postgresql/data'))
 }
 assert.equal(cfg.services['supplier-service'].environment.LTFT_SUPPLIER_LEGACY_GUARD_ENABLED,'true')
 assert.equal(cfg.services['catalog-service'].environment.LTFT_CATALOG_FREEZE_SUPPLIER_WRITES,'true')
})

test('shared PostgreSQL topology has isolated tmpfs and one database per service',()=>{
 const testFiles=['compose.yaml','compose.test.yaml','compose.supplier-split.test.yaml','compose.supplier-empty-cutover.test.yaml','compose.low-memory.dev.yaml','compose.shared-postgres.test.yaml']
 const args=['compose',...testFiles.flatMap(f=>['-f',f]),'config','--format','json']
 const cfg=JSON.parse(execFileSync('docker',args,{cwd:root,env,encoding:'utf8',stdio:['ignore','pipe','pipe']}))
 assert.equal(cfg.name,'gls-management-platform-test')
 const pg=cfg.services['shared-postgres']
 assert.ok(pg.tmpfs.some(x=>x.startsWith('/var/lib/postgresql/data')))
 assert.ok(!(pg.volumes??[]).some(x=>x.target==='/var/lib/postgresql/data'))
 assert.equal(pg.ports,undefined)
 for(const service of ['pickup','customer','workforce','identity','catalog','pricing','shipment','supplier']){
  const app=cfg.services[`${service}-service`],prefix=service.toUpperCase()
  assert.equal(app.environment[`${prefix}_DATABASE_URL`],`jdbc:postgresql://shared-postgres:5432/${service}`)
  assert.equal(app.environment[`${prefix}_DATABASE_USERNAME`],service)
  assert.ok(app.depends_on['shared-postgres'])
  assert.ok(!app.depends_on[`${service}-postgres`])
 }
 assert.equal(cfg.services['catalog-service'].environment.LTFT_CATALOG_FREEZE_SUPPLIER_WRITES,'true')
 assert.equal(cfg.services['supplier-service'].environment.LTFT_SUPPLIER_LEGACY_GUARD_ENABLED,'true')
})

test('combined maintenance and shared PostgreSQL starts only the isolated required services',()=>{
 const testFiles=['compose.yaml','compose.test.yaml','compose.supplier-split.test.yaml','compose.supplier-empty-cutover.test.yaml','compose.low-memory.dev.yaml','compose.shared-postgres.test.yaml','compose.maintenance.test.yaml']
 const args=['compose',...testFiles.flatMap(f=>['-f',f]),'config','--format','json']
 const cfg=JSON.parse(execFileSync('docker',args,{cwd:root,env,encoding:'utf8',stdio:['ignore','pipe','pipe']}))
 assert.equal(cfg.name,'gls-management-platform-test')
 const visited=new Set()
 function visit(name){if(visited.has(name))return;visited.add(name);for(const dep of Object.keys(cfg.services[name].depends_on??{}))visit(dep)}
 visit('api-gateway')
 assert.deepEqual([...visited].sort(),['api-gateway','catalog-service','customer-service','identity-service','keycloak','redis','shared-postgres','supplier-service'])
 assert.ok(cfg.services['shared-postgres'].tmpfs.some(x=>x.startsWith('/var/lib/postgresql/data')))
 assert.equal(cfg.services['shared-postgres'].ports,undefined)
 assert.equal(cfg.services['supplier-service'].environment.LTFT_SUPPLIER_LEGACY_GUARD_ENABLED,'true')
 assert.equal(cfg.services['catalog-service'].environment.LTFT_CATALOG_FREEZE_SUPPLIER_WRITES,'true')
})

test('minimal supplier maintenance omits customer service only in test topology',()=>{
 const testFiles=['compose.yaml','compose.test.yaml','compose.supplier-split.test.yaml','compose.supplier-empty-cutover.test.yaml','compose.low-memory.dev.yaml','compose.shared-postgres.test.yaml','compose.maintenance.test.yaml','compose.maintenance-minimal.test.yaml']
 const args=['compose',...testFiles.flatMap(f=>['-f',f]),'config','--format','json']
 const cfg=JSON.parse(execFileSync('docker',args,{cwd:root,env,encoding:'utf8',stdio:['ignore','pipe','pipe']}))
 assert.equal(cfg.name,'gls-management-platform-test')
 const visited=new Set()
 function visit(name){if(visited.has(name))return;visited.add(name);for(const dep of Object.keys(cfg.services[name].depends_on??{}))visit(dep)}
 visit('api-gateway')
 assert.deepEqual([...visited].sort(),['api-gateway','catalog-service','identity-service','keycloak','redis','shared-postgres','supplier-service'])
 assert.ok(cfg.services['shared-postgres'].tmpfs.some(x=>x.startsWith('/var/lib/postgresql/data')))
 assert.equal(cfg.services['supplier-service'].environment.LTFT_SUPPLIER_LEGACY_GUARD_ENABLED,'true')
 assert.equal(cfg.services['catalog-service'].environment.LTFT_CATALOG_FREEZE_SUPPLIER_WRITES,'true')
})
