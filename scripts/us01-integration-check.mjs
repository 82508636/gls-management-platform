import {assertTestIsolation} from './assert-test-isolation.mjs'
assertTestIsolation()
// Local development only. Creates one clearly named pickup fixture, then removes
// only that UUID and its own temporary Keycloak user. No existing data is edited.
import {execFileSync} from 'node:child_process'
import {createRequire} from 'node:module'
import {randomBytes} from 'node:crypto'
import {fileURLToPath} from 'node:url'
import assert from 'node:assert/strict'
const root=fileURLToPath(new URL('../',import.meta.url))
const compose=['compose','-f','compose.yaml','-f','compose.test.yaml']
const config=JSON.parse(execFileSync('docker',[...compose,'config','--format','json'],{cwd:root,encoding:'utf8',stdio:['ignore','pipe','pipe']}))
assert.equal(config.name,'gls-management-platform-test')
const {chromium}=createRequire(new URL('../work/e2e-runtime/package.json',import.meta.url))('playwright')
const suffix=randomBytes(8).toString('hex'),username=`e2e-us01-${suffix}`,password=`Test-${randomBytes(20).toString('base64url')}!aA1`
const kc='http://localhost:8180',app='http://localhost:5173',gateway='http://localhost:8090'
let browser,page,userId,pickupId,adminAccess,operationKey,access
async function renewAdmin() {
 const env=config.services.keycloak.environment
 const response=await fetch(`${kc}/realms/master/protocol/openid-connect/token`,{method:'POST',headers:{'Content-Type':'application/x-www-form-urlencoded'},body:new URLSearchParams({client_id:'admin-cli',grant_type:'password',username:env.KC_BOOTSTRAP_ADMIN_USERNAME,password:env.KC_BOOTSTRAP_ADMIN_PASSWORD}),signal:AbortSignal.timeout(60000)})
 assert.equal(response.status,200);adminAccess=(await response.json()).access_token
}
const fixture={code:`US01_${suffix.toUpperCase()}`,designation:`US01 TEST ${suffix}`,address:'US01 validation fixture',postalCode:'1000-001',locality:'Lisboa',country:'PT',openSaturday:false,openSunday:false,active:false}
async function admin(path,init={}) {
 let response=await fetch(`${kc}/admin/realms/ltft${path}`,{...init,headers:{Authorization:`Bearer ${adminAccess}`,'Content-Type':'application/json'},signal:AbortSignal.timeout(20000)})
 if(response.status===401){await renewAdmin();response=await fetch(`${kc}/admin/realms/ltft${path}`,{...init,headers:{Authorization:`Bearer ${adminAccess}`,'Content-Type':'application/json'},signal:AbortSignal.timeout(20000)})}
 assert.ok(response.ok,`Keycloak ${init.method??'GET'} status ${response.status}`);return response
}
try {
 await renewAdmin()
 const user=await admin('/users',{method:'POST',body:JSON.stringify({username,enabled:true,emailVerified:true,email:`${username}@example.test`,firstName:'US01',lastName:'Test',credentials:[{type:'password',value:password,temporary:false}]})})
 userId=user.headers.get('location').split('/').pop()
 const adminRole=await (await admin('/roles/ADMIN')).json()
 await admin(`/users/${userId}/role-mappings/realm`,{method:'POST',body:JSON.stringify([adminRole])})
 browser=await chromium.launch({headless:true,executablePath:'C:/Program Files/Google/Chrome/Application/chrome.exe'})
 page=await browser.newPage()
 page.on('request',request=>{if(request.url().startsWith(gateway+'/api/'))access=request.headers().authorization??access})
 await page.goto(app+'/entidades/pontos-pickup')
 await page.getByRole('button',{name:'Login',exact:true}).click()
 await page.getByLabel(/Username|Utilizador|Email/i).fill(username)
 await page.locator('input[name="password"]').fill(password)
 await page.getByRole('button',{name:/Sign In|Entrar|Iniciar sessão/i}).click()
 await page.waitForURL(url=>url.origin===app,{timeout:60000})
 await page.getByRole('heading',{name:'Pontos Pickup',exact:true}).waitFor({timeout:60000})
 await page.reload()
 await page.getByRole('heading',{name:'Pontos Pickup',exact:true}).waitFor({timeout:60000})
 assert.equal(await page.getByRole('button',{name:'Login',exact:true}).count(),0)
 assert.equal(new URL(page.url()).pathname,'/entidades/pontos-pickup')
 console.log('PASS refresh restores session and current page')

 let realWrites=0,statusChecks=0,lost=false;const dispatchedKeys=new Set()
 await page.route(gateway+'/api/pickup-points',async route=>{
  const request=route.request()
  if(request.method()!=='POST'||request.postDataJSON()?.code!==fixture.code)return route.continue()
  operationKey=request.headers()['idempotency-key']
  if(request.headers()['idempotency-status']==='true'){statusChecks++;return route.continue()}
  realWrites++
  dispatchedKeys.add(operationKey)
  try {
   const result=await route.fetch({timeout:60000})
   if(result.status()===201){
    pickupId=(await result.json()).id
    assert.equal(result.headers()['x-operation-state'],'COMPLETE','Durable ledger must be active')
    if(!lost){lost=true;return await route.fulfill({status:502,contentType:'application/json',body:'{}'})}
   }
   return await route.fulfill({response:result})
  } catch(error) {
   // Playwright's raw HTTP errors can contain Authorization headers.
   console.error('Response interception:',error.name)
   await route.abort('failed').catch(()=>{})
  }
 })
 const created=await page.evaluate(async fixture=>{
  const {initializeAuth}=await import('/src/auth.ts');const auth=await initializeAuth()
  const call=()=>auth.fetch('http://localhost:8090/api/pickup-points',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify(fixture)})
  const responses=await Promise.all([call(),call()]);return Promise.all(responses.map(async r=>({status:r.status,body:await r.json()})))
 },fixture)
 pickupId??=created[0]?.body.id
 assert.ok(created.every(result=>result.status===201&&result.body.id===pickupId))
 assert.ok(realWrites>=1);assert.equal(dispatchedKeys.size,1);assert.ok(statusChecks>=1)
 console.log('PASS lost real response and concurrent click: same durable operation key')

 execFileSync('docker',[...compose,'restart','pickup-service'],{cwd:root,stdio:['ignore','pipe','pipe']})
 let replay
 for(let attempt=0;attempt<30;attempt++){
  try{replay=await fetch(gateway+'/api/pickup-points',{method:'POST',headers:{Authorization:access,'Content-Type':'application/json','Idempotency-Key':operationKey,'Idempotency-Status':'true'},body:JSON.stringify(fixture),signal:AbortSignal.timeout(20000)});if(replay.status===201)break}catch{}
  await new Promise(resolve=>setTimeout(resolve,1000))
 }
 assert.equal(replay?.status,201);assert.equal((await replay.json()).id,pickupId)
 const count=execFileSync('docker',[...compose,'exec','-T','pickup-postgres','psql','-U','pickup','-d','pickup','-tAc',`SELECT count(*) FROM pickup_points WHERE code='${fixture.code}'`],{cwd:root,encoding:'utf8',stdio:['ignore','pipe','pipe']}).trim()
 assert.equal(count,'1')
 console.log('PASS restart: persisted result recovered and database contains exactly one row')

 const denied=await fetch(gateway+'/api/pickup-points',{method:'POST',headers:{'Content-Type':'application/json','Idempotency-Key':operationKey,'Idempotency-Status':'true'},body:JSON.stringify(fixture)})
 assert.equal(denied.status,401)
 console.log('PASS operation result is inaccessible without authentication')

 // Main reads under a real valid session. No mutation or fixture creation here.
 for(const path of ['/customers','/recipients','/suppliers','/pickup-points','/collaborators','/pricing/plans','/operational-services','/service-groups','/billing/zones','/shipments']) {
  const result=await page.evaluate(async path=>{const {initializeAuth}=await import('/src/auth.ts');const auth=await initializeAuth();const response=await auth.fetch('http://localhost:8090/api'+path);return response.status},path)
  assert.equal(result,200,path);console.log('PASS real list:',path)
 }
 await page.unroute(gateway+'/api/pickup-points')
 await admin(`/users/${userId}/role-mappings/realm`,{method:'DELETE',body:JSON.stringify([adminRole])})
 const driverRole=await (await admin('/roles/DRIVER')).json()
 await admin(`/users/${userId}/role-mappings/realm`,{method:'POST',body:JSON.stringify([driverRole])})
 await page.reload()
 await page.getByRole('heading',{name:'Acesso não autorizado',exact:true}).waitFor({timeout:60000})
 const revoked=await page.evaluate(async({fixture,operationKey})=>{const {initializeAuth}=await import('/src/auth.ts');const auth=await initializeAuth();return (await auth.fetch('http://localhost:8090/api/pickup-points',{method:'POST',headers:{'Content-Type':'application/json','Idempotency-Key':operationKey},body:JSON.stringify(fixture)})).status},{fixture,operationKey})
 assert.equal(revoked,403)
 console.log('PASS revoked role cannot replay a completed operation')
 console.log('PASS US01 integrated checks')
} catch(error) {
 console.error('US01 integration failed:',error.name,String(error.message).replace(/Bearer\s+\S+/g,'Bearer [redacted]').slice(0,600));process.exitCode=1
} finally {
 await page?.unrouteAll({behavior:'wait'}).catch(()=>{})
 await browser?.close()
 if(pickupId&&/^[0-9a-f-]{36}$/i.test(pickupId)){
  const removed=execFileSync('docker',[...compose,'exec','-T','pickup-postgres','psql','-U','pickup','-d','pickup','-v','ON_ERROR_STOP=1','-tAc',`DELETE FROM pickup_points WHERE id='${pickupId}' AND code='${fixture.code}' RETURNING id`],{cwd:root,encoding:'utf8',stdio:['ignore','pipe','pipe']})
  assert.ok(removed.includes(pickupId),'Cleanup must confirm the exact created row was removed')
  console.log('Removed only this run’s US01 pickup fixture')
 }
 if(userId)await admin('/users/'+userId,{method:'DELETE'})
}
