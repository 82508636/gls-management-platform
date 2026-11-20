import {assertTestIsolation} from './assert-test-isolation.mjs'
import {execFileSync} from 'node:child_process'
import {randomBytes} from 'node:crypto'
import assert from 'node:assert/strict'

assertTestIsolation()
const root=new URL('../',import.meta.url)
const config=JSON.parse(execFileSync('docker',['compose','-f','compose.yaml','-f','compose.test.yaml','config','--format','json'],{cwd:root,encoding:'utf8'}))
const env=config.services.keycloak.environment, kc='http://localhost:8180', gateway='http://localhost:8090'
const suffix=randomBytes(8).toString('hex'), name=`load-catalog-${suffix}`, password=`T-${randomBytes(20).toString('base64url')}!aA1`
const tokenRequest=async (realm,body)=>{const r=await fetch(`${kc}/realms/${realm}/protocol/openid-connect/token`,{method:'POST',headers:{'Content-Type':'application/x-www-form-urlencoded'},body:new URLSearchParams(body),signal:AbortSignal.timeout(15000)});assert.equal(r.status,200,`token ${realm}`);return (await r.json()).access_token}
const getAdminToken=()=>tokenRequest('master',{client_id:'admin-cli',grant_type:'password',username:env.KC_BOOTSTRAP_ADMIN_USERNAME,password:env.KC_BOOTSTRAP_ADMIN_PASSWORD})
let adminToken=await getAdminToken()
const admin=async (path,method='GET',body)=>{const r=await fetch(`${kc}/admin/realms/ltft${path}`,{method,headers:{Authorization:`Bearer ${adminToken}`,'Content-Type':'application/json'},body:body===undefined?undefined:JSON.stringify(body),signal:AbortSignal.timeout(15000)});assert(r.ok,`admin ${method} ${path}: ${r.status}`);return r}
let userId,clientId
try{
 let r=await admin('/clients','POST',{clientId:name,publicClient:true,enabled:true,directAccessGrantsEnabled:true,standardFlowEnabled:false});clientId=r.headers.get('location').split('/').pop()
 r=await admin('/users','POST',{username:name,enabled:true,emailVerified:true,email:`${name}@example.test`,firstName:'Teste',lastName:'Carga',credentials:[{type:'password',value:password,temporary:false}]});userId=r.headers.get('location').split('/').pop()
 const role=await (await admin('/roles/ADMIN')).json();await admin(`/users/${userId}/role-mappings/realm`,'POST',[role])
 const token=await tokenRequest('ltft',{client_id:name,grant_type:'password',username:name,password})
 const headers={Authorization:`Bearer ${token}`}
 if(process.argv.includes('--service-paths-smoke')) {
  for(const [oldPath,newPath] of [
   ['/api/customers','/api/customer-service/customers'],
   ['/api/recipients','/api/customer-service/recipients'],
   ['/api/shipments','/api/shipment-service/shipments'],
   ['/api/pickup-points','/api/pickup-service/pickup-points'],
   ['/api/collaborators','/api/workforce-service/collaborators'],
   ['/api/reference-data/drivers','/api/workforce-service/reference-data/drivers'],
   ['/api/admin/users','/api/identity-service/admin/users'],
   ['/api/operational-services','/api/catalog-service/operational-services'],
   ['/api/service-groups','/api/catalog-service/service-groups'],
   ['/api/billing/zones','/api/catalog-service/billing/zones'],
   ['/api/additional-fees','/api/catalog-service/additional-fees'],
   ['/api/suppliers','/api/catalog-service/suppliers'],
   ['/api/pricing/plans','/api/pricing-service/pricing/plans'],
  ]) {
   for(const path of [oldPath,newPath]){const response=await fetch(`${gateway}${path}`,{headers,signal:AbortSignal.timeout(30000)});assert.equal(response.status,200,`${path}: HTTP ${response.status}`)}
   console.log(`OK ${newPath}`)
  }
 } else {
 for(const path of ['/api/operational-services','/api/catalog/operational-services','/api/service-groups','/api/catalog/service-groups']){const result=await fetch(`${gateway}${path}`,{headers,signal:AbortSignal.timeout(30000)});assert.equal(result.status,200,`baseline ${path}`)}
 const paths=['/api/catalog/operational-services','/api/catalog/service-groups','/api/catalog/billing/zones','/api/suppliers','/api/additional-fees']
 const report=[]
 for(const concurrency of [1,5,10,20,40]){
  const samples=[],statuses={},durationMs=12000,start=performance.now();let count=0
  await Promise.all(Array.from({length:concurrency},async()=>{while(performance.now()-start<durationMs){const t=performance.now();try{const r=await fetch(`${gateway}${paths[count++%paths.length]}`,{headers,signal:AbortSignal.timeout(15000)});await r.arrayBuffer();statuses[r.status]=(statuses[r.status]??0)+1}catch{statuses.error=(statuses.error??0)+1}samples.push(performance.now()-t)}}))
  samples.sort((a,b)=>a-b);const elapsed=(performance.now()-start)/1000,q=p=>Math.round(samples[Math.min(samples.length-1,Math.floor(samples.length*p))]);report.push({concurrency,requests:samples.length,elapsedSeconds:+elapsed.toFixed(2),requestsPerSecond:+(samples.length/elapsed).toFixed(2),p50Ms:q(.5),p95Ms:q(.95),p99Ms:q(.99),statuses})
  console.log(JSON.stringify(report.at(-1)))
  if((statuses[429]??0)+(statuses[500]??0)+(statuses[502]??0)+(statuses[503]??0)+(statuses[504]??0)+(statuses.error??0)>samples.length*.1){console.log('Carga interrompida: mais de 10% de erros ou limitação.');break}
 }
 }
} finally {adminToken=await getAdminToken();if(userId)await admin(`/users/${userId}`,'DELETE');if(clientId)await admin(`/clients/${clientId}`,'DELETE')}
