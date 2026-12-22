import {execFileSync} from 'node:child_process'
import {fileURLToPath} from 'node:url'
import {assertTestTopology} from './test-isolation-topology.mjs'

const root=fileURLToPath(new URL('../',import.meta.url))
const project='gls-management-platform-test'
const databaseServices=['pickup-postgres','customer-postgres','workforce-postgres','identity-postgres','catalog-postgres','pricing-postgres','shipment-postgres']
function inspect(service){
 const ids=execFileSync('docker',['ps','-q','--filter',`label=com.docker.compose.project=${project}`,'--filter',`label=com.docker.compose.service=${service}`],{cwd:root,encoding:'utf8',stdio:['ignore','pipe','pipe']}).trim().split(/\s+/).filter(Boolean)
 if(ids.length!==1)throw new Error(`O serviço isolado ${service} não está disponível.`)
 const result=JSON.parse(execFileSync('docker',['inspect',ids[0]],{cwd:root,encoding:'utf8',stdio:['ignore','pipe','pipe']}))[0]
 if(result.Config?.Labels?.['com.docker.compose.project']!==project||!result.State?.Running)throw new Error(`O serviço ${service} não pertence ao ambiente de testes.`)
 return result
}
export function assertTestIsolation({maintenance=false,noCustomer=false}={}){
 try{
  const shared=process.env.LTFT_TEST_SHARED_DATABASES==='1'
  if(process.env.LTFT_TEST_SHARED_DATABASES&&!shared)throw new Error('Modo de base partilhada inválido.')
  if(shared&&(process.env.CI!=='true'||process.env.COMPOSE_PROJECT_NAME!==project||process.env.LTFT_TEST_SUPPLIER_CUTOVER!=='empty'))throw new Error('A base partilhada só é permitida na CI isolada.')
  if(maintenance&&(!shared||process.env.LTFT_TEST_SHARED_MAINTENANCE!=='1'))throw new Error('Manutenção partilhada exige opção explícita na CI isolada.')
  if(noCustomer&&(!maintenance||process.env.LTFT_TEST_MAINTENANCE_NO_CUSTOMER!=='1'))throw new Error('Manutenção sem clientes exige opção explícita na CI isolada.')
  for(const [name,expected] of [['KEYCLOAK_BASE_URL','http://localhost:8180'],['GATEWAY_BASE_URL','http://localhost:8090'],['E2E_APP_URL','http://localhost:5173']])if(process.env[name]&&process.env[name].replace(/\/$/,'')!==expected)throw new Error(`${name} não aponta para a topologia de testes esperada.`)
  const config=JSON.parse(execFileSync('docker',['compose','-f','compose.yaml','-f','compose.test.yaml','config','--format','json'],{cwd:root,encoding:'utf8',stdio:['ignore','pipe','pipe']}))
  if(config.name!==project)throw new Error('O projeto Compose de testes não está configurado corretamente.')
  if(shared){
   const db=inspect('shared-postgres'),destination='/var/lib/postgresql/data'
   const tmpfs=Object.prototype.hasOwnProperty.call(db.HostConfig?.Tmpfs??{},destination)||db.HostConfig?.Mounts?.some(m=>m.Target===destination&&m.Type==='tmpfs')
   if(!tmpfs||db.Mounts?.some(m=>m.Destination===destination&&m.Type!=='tmpfs'))throw new Error('A base partilhada não usa tmpfs isolado.')
   checkNetworks(db,'shared-postgres')
   const bindings=Object.values(db.NetworkSettings?.Ports??{}).flatMap(v=>v??[])
   if(bindings.length)throw new Error('A base partilhada não deve ter portas publicadas.')
   for(const service of [...databaseServices,'supplier-postgres']){
    const active=execFileSync('docker',['ps','-q','--filter',`label=com.docker.compose.project=${project}`,'--filter',`label=com.docker.compose.service=${service}`],{cwd:root,encoding:'utf8'}).trim()
    if(active)throw new Error(`${service} original ainda está ativo.`)
   }
   for(const service of (maintenance?(noCustomer?['identity','catalog','supplier']:['customer','identity','catalog','supplier']):['pickup','customer','workforce','identity','catalog','pricing','shipment','supplier'])){
    const env=inspect(`${service}-service`).Config?.Env??[],prefix=service.toUpperCase()
    for(const entry of [`${prefix}_DATABASE_URL=jdbc:postgresql://shared-postgres:5432/${service}`,`${prefix}_DATABASE_USERNAME=${service}`])if(!env.includes(entry))throw new Error(`Ligação partilhada inválida em ${service}.`)
   }
   if(maintenance)for(const service of (noCustomer?['pickup','workforce','pricing','shipment','customer']:['pickup','workforce','pricing','shipment'])){
    const active=execFileSync('docker',['ps','-q','--filter',`label=com.docker.compose.project=${project}`,'--filter',`label=com.docker.compose.service=${service}-service`],{cwd:root,encoding:'utf8'}).trim()
    if(active)throw new Error(`${service}-service não deve estar ativo em manutenção.`)
   }
  }else for(const service of databaseServices){const container=inspect(service),destination='/var/lib/postgresql/data',tmpfs=Object.prototype.hasOwnProperty.call(container.HostConfig?.Tmpfs??{},destination)||container.HostConfig?.Mounts?.some(m=>m.Target===destination&&m.Type==='tmpfs');if(!tmpfs||container.Mounts?.some(m=>m.Destination===destination&&m.Type!=='tmpfs'))throw new Error(`${service} não usa armazenamento temporário isolado.`);checkNetworks(container,service)}
  for(const [service,port] of [['keycloak','8180'],['api-gateway','8090']]){
   const container=inspect(service),bindings=Object.values(container.NetworkSettings?.Ports??{}).flatMap(v=>v??[])
   if(!bindings.some(b=>b.HostPort===port&&['127.0.0.1','::1'].includes(b.HostIp)))throw new Error(`${service} não está ligado à porta local de testes ${port}.`)
   checkNetworks(container,service)
   if(service==='keycloak'){
    const destination='/opt/keycloak/data',tmpfs=Object.prototype.hasOwnProperty.call(container.HostConfig?.Tmpfs??{},destination)||container.HostConfig?.Mounts?.some(m=>m.Target===destination&&m.Type==='tmpfs')
    if(!tmpfs||container.Mounts?.some(m=>m.Type==='volume'&&m.Destination.startsWith(destination)))throw new Error('O Keycloak de teste não usa armazenamento temporário isolado.')
   }
  }
  for(const service of (maintenance?(noCustomer?['identity-service','catalog-service']:['customer-service','identity-service','catalog-service']):['pickup-service','customer-service','workforce-service','identity-service','catalog-service','pricing-service','shipment-service']))checkNetworks(inspect(service),service)
  // Always detect a cutover topology, even if a caller forgot to opt in. Some
  // integration-test cleanup depends on the fee owner and must fail closed.
  const pricing=maintenance?JSON.parse(execFileSync('docker',['inspect',`${project}-pricing-service-1`],{cwd:root,encoding:'utf8'}))[0]:inspect('pricing-service')
  if(maintenance&&(pricing.Config?.Labels?.['com.docker.compose.project']!==project||pricing.State?.Running))throw new Error('pricing-service de teste deve estar parado.')
  assertTestTopology({gatewayEnv:inspect('api-gateway').Config?.Env??[],pricingEnv:pricing.Config?.Env??[],requestedCutover:process.env.LTFT_TEST_SUPPLIER_CUTOVER})
  if(['1','empty'].includes(process.env.LTFT_TEST_SUPPLIER_CUTOVER)){
   if(!shared){const supplierDb=inspect('supplier-postgres'), destination='/var/lib/postgresql/data'
   const tmpfs=Object.prototype.hasOwnProperty.call(supplierDb.HostConfig?.Tmpfs??{},destination)||supplierDb.HostConfig?.Mounts?.some(m=>m.Target===destination&&m.Type==='tmpfs')
   if(!tmpfs||supplierDb.Mounts?.some(m=>m.Destination===destination&&m.Type!=='tmpfs'))throw new Error('A base de fornecedores não usa armazenamento temporário isolado.')
   checkNetworks(supplierDb,'supplier-postgres')}
   for(const service of (maintenance?['supplier-service','api-gateway']:['supplier-service','pricing-service','api-gateway']))checkNetworks(inspect(service),service)
   const contains=(service,expected)=>{const env=inspect(service).Config?.Env??[];for(const value of expected)if(!env.includes(value))throw new Error(`${service} não tem a configuração de corte isolado esperada.`)}
   contains('supplier-service',[`SUPPLIER_DATABASE_URL=jdbc:postgresql://${shared?'shared-postgres':'supplier-postgres'}:5432/supplier`])
   contains('api-gateway',['SUPPLIER_SERVICE_URL=http://supplier-service:8088'])
   if(process.env.LTFT_TEST_SUPPLIER_CUTOVER==='empty'){
    contains('catalog-service',['LTFT_CATALOG_FREEZE_SUPPLIER_WRITES=true','LTFT_CATALOG_SUPPLIERS_REMOTE_ENABLED=true'])
    contains('supplier-service',['LTFT_SUPPLIER_LEGACY_GUARD_ENABLED=true','LTFT_SUPPLIER_LEGACY_CATALOG_URL=http://catalog-service:8085'])
   }
   if(process.env.LTFT_TEST_SUPPLIER_CUTOVER==='1'){
    contains('pricing-service',['LTFT_PRICING_OWN_FEES_ENABLED=true','SUPPLIER_SERVICE_URL=http://supplier-service:8088'])
    contains('api-gateway',['ADDITIONAL_FEES_SERVICE_URL=http://pricing-service:8086'])
   }
  }
 }catch(error){throw new Error(`Teste de escrita bloqueado: ${error instanceof Error?error.message:'não foi possível verificar o isolamento'}. Inicie apenas a topologia compose.test.yaml; nunca use a base de trabalho.`)}
}
function checkNetworks(container,service){const networks=Object.keys(container.NetworkSettings?.Networks??{});if(!networks.length||networks.some(name=>!name.startsWith(project+'_')))throw new Error(`${service} não usa apenas a rede isolada de testes.`)}
