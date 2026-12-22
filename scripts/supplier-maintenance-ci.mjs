// Read-only supplier API check against explicitly verified disposable CI containers.
import assert from 'node:assert/strict'
import {execFileSync} from 'node:child_process'
import {createHash,randomBytes} from 'node:crypto'
import {assertTestIsolation} from './assert-test-isolation.mjs'
assert.equal(process.env.CI,'true')
assert.equal(process.env.COMPOSE_PROJECT_NAME,'gls-management-platform-test')
assert.equal(process.env.LTFT_TEST_SUPPLIER_CUTOVER,'empty')
const project='gls-management-platform-test'
const inspect=service=>JSON.parse(execFileSync('docker',['inspect',`${project}-${service}-1`],{encoding:'utf8'}))[0]
const shared=process.env.LTFT_TEST_SHARED_DATABASES==='1'
const maintenance=process.env.LTFT_TEST_SHARED_MAINTENANCE==='1'
const noCustomer=process.env.LTFT_TEST_MAINTENANCE_NO_CUSTOMER==='1'
if(maintenance&&!shared)throw new Error('Manutenção partilhada exige base partilhada isolada.')
if(noCustomer&&!maintenance)throw new Error('Modo sem clientes exige manutenção isolada.')
if(shared)assertTestIsolation({maintenance,noCustomer})
else {
for(const service of ['identity-postgres','customer-postgres','catalog-postgres','supplier-postgres','keycloak','identity-service','customer-service','catalog-service','supplier-service','api-gateway','redis']){
 const c=inspect(service)
 assert.equal(c.Config.Labels['com.docker.compose.project'],project)
 assert(c.State.Running,`${service} must be running`)
 assert(Object.keys(c.NetworkSettings.Networks).every(n=>n.startsWith(project+'_')))
 if(service.endsWith('-postgres')||service==='keycloak'){
  const path=service==='keycloak'?'/opt/keycloak/data':'/var/lib/postgresql/data'
  assert(Object.hasOwn(c.HostConfig.Tmpfs??{},path)||(c.HostConfig.Mounts??[]).some(m=>m.Target===path&&m.Type==='tmpfs'),`${service} must use tmpfs`)
  assert(!(c.Mounts??[]).some(m=>m.Destination===path&&m.Type!=='tmpfs'))
 }
}
for(const service of ['pickup','workforce','pricing','shipment']){
 for(const suffix of ['service','postgres'])assert.equal(inspect(`${service}-${suffix}`).State.Running,false,`${service}-${suffix} must be stopped`)
}
const gateway=inspect('api-gateway').Config.Env
const supplier=inspect('supplier-service').Config.Env
const catalog=inspect('catalog-service').Config.Env
assert(gateway.includes('SUPPLIER_SERVICE_URL=http://supplier-service:8088'))
assert(supplier.includes('LTFT_SUPPLIER_LEGACY_GUARD_ENABLED=true'))
assert(catalog.includes('LTFT_CATALOG_FREEZE_SUPPLIER_WRITES=true'))
}
const config=JSON.parse(execFileSync('docker',['compose','-f','compose.yaml','-f','compose.test.yaml','config','--format','json'],{encoding:'utf8'}))
const master=config.services.keycloak.environment,kc='http://localhost:8180',gatewayUrl='http://localhost:8090',redirect='http://localhost:5173/'
const form={'Content-Type':'application/x-www-form-urlencoded'},suffix=randomBytes(8).toString('hex')
const username=`maintenance-${suffix}`,password=`Test-${randomBytes(24).toString('base64url')}!aA1`
async function admin(path,init={}){
 const token=await fetch(`${kc}/realms/master/protocol/openid-connect/token`,{method:'POST',headers:form,body:new URLSearchParams({client_id:'admin-cli',grant_type:'password',username:master.KC_BOOTSTRAP_ADMIN_USERNAME,password:master.KC_BOOTSTRAP_ADMIN_PASSWORD})})
 assert.equal(token.status,200)
 const r=await fetch(`${kc}/admin/realms/ltft${path}`,{...init,headers:{Authorization:`Bearer ${(await token.json()).access_token}`,'Content-Type':'application/json'}})
 assert(r.ok,`Keycloak temporary user: ${r.status}`);return r
}
let userId
try {
 const created=await admin('/users',{method:'POST',body:JSON.stringify({username,enabled:true,emailVerified:true,firstName:'Maintenance',lastName:'Test',email:`${username}@example.test`,credentials:[{type:'password',value:password,temporary:false}]})})
 userId=created.headers.get('location').split('/').pop()
 const role=await (await admin('/roles/ADMIN')).json()
 await admin(`/users/${userId}/role-mappings/realm`,{method:'POST',body:JSON.stringify([role])})
 const verifier=randomBytes(48).toString('base64url'),state=randomBytes(24).toString('base64url'),challenge=createHash('sha256').update(verifier).digest('base64url'),cookies=new Map()
 async function session(url,options={}){const headers=new Headers(options.headers);if(cookies.size)headers.set('Cookie',[...cookies].map(([k,v])=>`${k}=${v}`).join('; '));const r=await fetch(url,{...options,headers,redirect:'manual'});for(const value of r.headers.getSetCookie()){const [name,...rest]=value.split(';',1)[0].split('=');cookies.set(name,rest.join('='))}return r}
 const auth=new URL(`${kc}/realms/ltft/protocol/openid-connect/auth`)
 auth.search=new URLSearchParams({client_id:'ltft-web',redirect_uri:redirect,response_type:'code',scope:'openid profile email',state,code_challenge:challenge,code_challenge_method:'S256'})
 const login=await session(auth);assert.equal(login.status,200)
 const html=await login.text(),action=html.match(/<form[^>]+(?:id="kc-form-login"[^>]+action|action)="([^"]+)"/i)?.[1];assert(action)
 let response=await session(action.replaceAll('&amp;','&').replaceAll('&#x3D;','=').replaceAll('&#61;','='),{method:'POST',headers:form,body:new URLSearchParams({username,password,credentialId:''})}),code
 for(let i=0;i<10;i++){const location=response.headers.get('location');assert(location);const dest=new URL(location,kc);if(dest.origin===new URL(redirect).origin){assert.equal(dest.searchParams.get('state'),state);code=dest.searchParams.get('code');break}response=await session(dest)}
 assert(code)
 const token=await fetch(`${kc}/realms/ltft/protocol/openid-connect/token`,{method:'POST',headers:form,body:new URLSearchParams({grant_type:'authorization_code',client_id:'ltft-web',code,code_verifier:verifier,redirect_uri:redirect})})
 assert.equal(token.status,200)
 const accessToken=(await token.json()).access_token
 const query=()=>fetch(`${gatewayUrl}/api/supplier-service/suppliers/categories`,{headers:{Authorization:`Bearer ${accessToken}`},signal:AbortSignal.timeout(60000)})
 const api=await query()
 assert.equal(api.status,200,'Authenticated supplier list must be available')
 assert(Array.isArray(await api.json()))
 if(shared){
  const fixture='22222222-2222-4222-8222-222222222222'
  const get=path=>fetch(`${gatewayUrl}${path}`,{headers:{Authorization:`Bearer ${accessToken}`},signal:AbortSignal.timeout(60000)})
  const supplier=await get(`/api/supplier-service/suppliers/${fixture}`)
  assert.equal(supplier.status,200);assert.equal((await supplier.json()).data.shortName,'Fornecedor teste')
  const certificates=await get(`/api/supplier-service/suppliers/${fixture}/certificates`)
  assert.equal(certificates.status,200);assert((await certificates.json()).some(c=>c.id==='55555555-5555-4555-8555-555555555555'))
  console.log('PASS: synthetic supplier and certificate are accessible through the authenticated API.')
  if(noCustomer){
   let status
   try{status=(await get('/api/customer-service/customers')).status}catch{status=503}
   assert(status>=500,`Unavailable customer service must not report success: ${status}`)
   console.log(`PASS: customer service unavailable in restricted maintenance (${status}).`)
  }
 }
 if(!shared)console.log('PASS: authenticated supplier API works with pickup, workforce, pricing and shipment stopped; no application data written.')
 else {
  const db=`${project}-shared-postgres-1`
  const count=(user,table)=>execFileSync('docker',['exec',db,'psql','-U',user,'-d',user,'-Atc',`select count(*) from ${table}`],{encoding:'utf8'}).trim()
  const before=[count('supplier','suppliers'),count('supplier','supplier_certificates'),count('catalog','billing_zones')]
  assert.notEqual(before[0],'0','synthetic supplier fixture required')
  assert.notEqual(before[1],'0','synthetic certificate fixture required')
  assert.notEqual(before[2],'0','synthetic billing-zone fixture required')
  execFileSync('docker',['pause',db],{stdio:'ignore'})
  try{
   let status
   try{status=(await query()).status}catch{status=503}
   assert(status>=500,`Database outage must not report success: ${status}`)
   console.log(`PASS: shared database outage fails closed (${status}).`)
  }finally{execFileSync('docker',['unpause',db],{stdio:'ignore'})}
  const deadline=Date.now()+180000
  let recovered=false
  while(Date.now()<deadline){try{const r=await query();if(r.status===200){recovered=true;break}}catch{};await new Promise(r=>setTimeout(r,3000))}
  assert(recovered,'Supplier API did not recover after the shared database became available')
  assert.deepEqual([count('supplier','suppliers'),count('supplier','supplier_certificates'),count('catalog','billing_zones')],before)
  console.log('PASS: authenticated access recovered; synthetic suppliers, certificates and billing zones remained unchanged.')
 }
} finally {if(userId)await admin(`/users/${userId}`,{method:'DELETE'})}
