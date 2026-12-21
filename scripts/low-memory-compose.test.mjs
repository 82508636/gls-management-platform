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
