import {spawnSync} from 'node:child_process'
import {fileURLToPath} from 'node:url'
import {test} from 'node:test'
import assert from 'node:assert/strict'

const root=fileURLToPath(new URL('../',import.meta.url))
const files=['compose.yaml','compose.test.yaml','compose.supplier-split.test.yaml','compose.supplier-empty-cutover.test.yaml','compose.light.test.yaml']
const env={...process.env}
for(const name of ['PICKUP_POSTGRES_PASSWORD','CUSTOMER_POSTGRES_PASSWORD','WORKFORCE_POSTGRES_PASSWORD','IDENTITY_POSTGRES_PASSWORD','CATALOG_POSTGRES_PASSWORD','PRICING_POSTGRES_PASSWORD','SHIPMENT_POSTGRES_PASSWORD','KEYCLOAK_ADMIN_PASSWORD','KEYCLOAK_JML_CLIENT_SECRET'])env[name]='dummy-light-config-only'
const result=spawnSync('docker',['compose','--env-file','.env.example',...files.flatMap(f=>['-f',f]),'config','--format','json'],{cwd:root,env,encoding:'utf8',maxBuffer:4*1024*1024})
assert.equal(result.status,0,'A configuração leve deve ser válida.')
const model=JSON.parse(result.stdout)

test('o perfil continua a usar o projeto e bases temporárias isoladas',()=>{
 assert.equal(model.name,'gls-management-platform-test')
 for(const name of ['pickup','customer','workforce','identity','catalog','pricing','shipment','supplier']){
  const db=model.services[`${name}-postgres`]
  assert.ok(db,`Base ${name} necessária`)
  assert.ok(db.tmpfs.some(m=>(typeof m==='string'?m:m.target).startsWith('/var/lib/postgresql/data')))
  assert.ok(!(db.volumes??[]).some(v=>v.target==='/var/lib/postgresql/data'))
  assert.ok(!db.ports?.length)
 }
})
test('mantém os serviços e o bloqueio de pedidos antigos',()=>{
 for(const name of ['pickup','customer','workforce','identity','catalog','pricing','shipment','supplier','api-gateway','keycloak']) assert.ok(model.services[name.endsWith('gateway')||name==='keycloak'?name:`${name}-service`],name)
 assert.equal(model.services['catalog-service'].environment.LTFT_CATALOG_FREEZE_SUPPLIER_WRITES,'true')
 assert.equal(model.services['supplier-service'].environment.LTFT_SUPPLIER_LEGACY_GUARD_ENABLED,'true')
 assert.equal(model.services['api-gateway'].environment.SUPPLIER_SERVICE_URL,'http://supplier-service:8088')
 assert.ok(!model.services['api-gateway'].environment.ADDITIONAL_FEES_SERVICE_URL)
})
test('limita memória sem remover verificações de saúde',()=>{
 for(const name of ['pickup','customer','workforce','identity','catalog','pricing','shipment','supplier']){
  const service=model.services[`${name}-service`]
  assert.equal(Number(service.mem_limit),320*1024*1024)
  assert.match(service.environment.JAVA_TOOL_OPTIONS,/-Xmx128m/)
  assert.ok(service.healthcheck?.test?.length)
 }
 assert.equal(Number(model.services.keycloak.mem_limit),512*1024*1024)
 assert.ok(model.services.keycloak.healthcheck?.test?.length)
 assert.ok(model.services['api-gateway'].healthcheck?.test?.length)
})
