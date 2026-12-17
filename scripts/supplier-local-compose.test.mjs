// Static Compose configuration only: never starts or changes any container.
import {spawnSync} from 'node:child_process'
import {fileURLToPath} from 'node:url'
import {test} from 'node:test'
import assert from 'node:assert/strict'

const root=fileURLToPath(new URL('../',import.meta.url))
const base=['compose','--env-file','.env.example','-p','ltft-supplier-config-check',
 '-f','compose.yaml','-f','compose.dev.yaml','-f','compose.supplier.dev.yaml']
const secretNames=['PICKUP_POSTGRES_PASSWORD','CUSTOMER_POSTGRES_PASSWORD','WORKFORCE_POSTGRES_PASSWORD',
 'IDENTITY_POSTGRES_PASSWORD','CATALOG_POSTGRES_PASSWORD','PRICING_POSTGRES_PASSWORD',
 'SHIPMENT_POSTGRES_PASSWORD','KEYCLOAK_ADMIN_PASSWORD','KEYCLOAK_JML_CLIENT_SECRET']
const env={...process.env,COMPOSE_PROFILES:'',SUPPLIER_POSTGRES_DB:'supplier',SUPPLIER_POSTGRES_USER:'supplier',
 SUPPLIER_POSTGRES_PASSWORD:'dummy-isolated-config-only'}
for(const name of secretNames)env[name]='dummy-isolated-config-only'
// Ensure test results cannot inherit a real cutover target from the caller.
for(const name of ['SUPPLIER_SERVICE_URL','ADDITIONAL_FEES_SERVICE_URL','LTFT_PRICING_OWN_FEES_ENABLED'])delete env[name]
function config(args=[],overrides={}){
 return spawnSync('docker',[...base,...args,'config','--format','json'],{
  cwd:root,env:{...env,...overrides},encoding:'utf8',maxBuffer:4*1024*1024
 })
}
function parsed(args=[]){const result=config(args);assert.equal(result.status,0,'Compose config deve ser válida');return JSON.parse(result.stdout)}

test('preparação exige password e não inicia o perfil automaticamente',()=>{
 assert.notEqual(config([], {SUPPLIER_POSTGRES_PASSWORD:''}).status,0,'Password vazia deve ser recusada')
 const plain=parsed()
 assert.equal(plain.services['supplier-service'],undefined)
 assert.equal(plain.services['supplier-postgres'],undefined)
})

test('preparação cria base persistente e isolada sem mudar encaminhamento',()=>{
 const model=parsed(['--profile','supplier-preparation'])
 const db=model.services['supplier-postgres'],service=model.services['supplier-service']
 assert.ok(db);assert.ok(service)
 assert.ok(db.volumes.some(v=>v.type==='volume'&&v.source==='supplier-postgres-data'&&v.target==='/var/lib/postgresql/data'))
 assert.ok(!db.tmpfs);assert.ok(!db.ports);assert.ok(!service.ports)
 assert.equal(db.environment.POSTGRES_PASSWORD,'dummy-isolated-config-only')
 assert.equal(service.environment.SUPPLIER_DATABASE_PASSWORD,'dummy-isolated-config-only')
 assert.equal(service.environment.SUPPLIER_DATABASE_URL,'jdbc:postgresql://supplier-postgres:5432/supplier')
 assert.ok(!model.services['api-gateway'].environment.SUPPLIER_SERVICE_URL)
 assert.ok(!model.services['api-gateway'].environment.ADDITIONAL_FEES_SERVICE_URL)
 assert.ok(!model.services['pricing-service'].environment.LTFT_PRICING_OWN_FEES_ENABLED)
 assert.ok(!model.services['pricing-service'].environment.SUPPLIER_SERVICE_URL)
})

test('o overlay de corte muda os três encaminhamentos apenas quando selecionado',()=>{
 const model=parsed(['-f','compose.supplier-cutover.dev.yaml','--profile','supplier-preparation'])
 assert.equal(model.services['api-gateway'].environment.SUPPLIER_SERVICE_URL,'http://supplier-service:8088')
 assert.equal(model.services['api-gateway'].environment.ADDITIONAL_FEES_SERVICE_URL,'http://pricing-service:8086')
 assert.equal(model.services['pricing-service'].environment.SUPPLIER_SERVICE_URL,'http://supplier-service:8088')
 assert.equal(model.services['pricing-service'].environment.LTFT_PRICING_OWN_FEES_ENABLED,'true')
})

test('o corte de fornecedores vazios preserva o catálogo e o encaminhamento das taxas',()=>{
 const model=parsed(['-f','compose.supplier-empty-cutover.dev.yaml','--profile','supplier-preparation'])
 assert.equal(model.services['api-gateway'].environment.SUPPLIER_SERVICE_URL,'http://supplier-service:8088')
 assert.equal(model.services['catalog-service'].environment.LTFT_CATALOG_FREEZE_SUPPLIER_WRITES,'true')
 assert.equal(model.services['supplier-service'].environment.LTFT_SUPPLIER_LEGACY_GUARD_ENABLED,'true')
 assert.equal(model.services['supplier-service'].environment.LTFT_SUPPLIER_LEGACY_CATALOG_URL,'http://catalog-service:8085')
 assert.ok(!model.services['api-gateway'].environment.ADDITIONAL_FEES_SERVICE_URL)
 assert.ok(!model.services['pricing-service'].environment.LTFT_PRICING_OWN_FEES_ENABLED)
 assert.ok(!model.services['pricing-service'].environment.SUPPLIER_SERVICE_URL)
 assert.ok(model.services['catalog-postgres'].volumes.some(v=>v.source==='catalog-postgres-data'))
})
