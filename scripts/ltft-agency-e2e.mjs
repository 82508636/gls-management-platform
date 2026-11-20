import {assertTestIsolation} from './assert-test-isolation.mjs'
assertTestIsolation()
// Local regression: unique agency, customer numbering and operational restrictions through the Gateway.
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
const suffix=randomBytes(8).toString('hex'), username=`e2e-agency-${suffix}`, marker=`E2E_AGENCY_${suffix.toUpperCase()}`
const password=`Test-${randomBytes(20).toString('base64url')}!aA1`
const kc='http://localhost:8180',app='http://localhost:5173',gateway='http://localhost:8090'
let userId,browser,page,authorization
const coldOnly=process.argv.includes('--cold-login-only')
const initialResponses=[]
async function adminToken() {
  const env=config.services.keycloak.environment
  const r=await fetch(`${kc}/realms/master/protocol/openid-connect/token`,{method:'POST',headers:{'Content-Type':'application/x-www-form-urlencoded'},body:new URLSearchParams({client_id:'admin-cli',grant_type:'password',username:env.KC_BOOTSTRAP_ADMIN_USERNAME,password:env.KC_BOOTSTRAP_ADMIN_PASSWORD}),signal:AbortSignal.timeout(20000)})
  assert.equal(r.status,200);return (await r.json()).access_token
}
async function admin(path,token,init={}) {
  const r=await fetch(`${kc}/admin/realms/ltft${path}`,{...init,headers:{Authorization:`Bearer ${token}`,'Content-Type':'application/json'},signal:AbortSignal.timeout(20000)})
  assert(r.ok,`Keycloak HTTP ${r.status}`);return r
}
async function api(path,method='GET',body) {
  const started=performance.now()
  const response=await fetch(`${gateway}/api${path}`,{method,headers:{Authorization:authorization,'Content-Type':'application/json'},body:body?JSON.stringify(body):undefined,signal:AbortSignal.timeout(25000)})
  console.log(`API ${method} ${path.split('?')[0]} status=${response.status} durationMs=${Math.round(performance.now()-started)} correlation=${response.headers.get('X-Correlation-ID') ?? 'unavailable'}`)
  return response
}
try {
  if(coldOnly) {
    const discoveryPath='/realms/ltft/.well-known/openid-configuration'
    const external=await (await fetch(`${kc}${discoveryPath}`,{signal:AbortSignal.timeout(10000)})).json()
    const internal=JSON.parse(execFileSync('docker',[...compose,'exec','-T','customer-postgres','wget','-qO-',`http://keycloak:8080${discoveryPath}`],{cwd:root,encoding:'utf8',timeout:15000}))
    assert.equal(external.issuer,`${kc}/realms/ltft`)
    assert.equal(internal.issuer,external.issuer,'Internal and browser token issuers must match')
    console.log('PASS issuer: identical on internal and browser discovery endpoints')
  }
  const token=await adminToken()
  const created=await admin('/users',token,{method:'POST',body:JSON.stringify({username,enabled:true,emailVerified:true,email:`${username}@example.test`,firstName:'E2E',lastName:'Agency',credentials:[{type:'password',value:password,temporary:false}]})})
  userId=created.headers.get('location').split('/').pop()
  await admin(`/users/${userId}/role-mappings/realm`,token,{method:'POST',body:JSON.stringify([await (await admin('/roles/ADMIN',token)).json()])})
  browser=await chromium.launch({headless:true,executablePath:'C:/Program Files/Google/Chrome/Application/chrome.exe'})
  page=await browser.newPage({viewport:{width:1440,height:960}})
  if(coldOnly)page.on('response',response=>{
    if(response.url().startsWith(`${gateway}/api/`) && response.request().method()==='GET') {
      const result={path:new URL(response.url()).pathname,status:response.status()}
      initialResponses.push(result)
      console.log(`FIRST LOGIN ${result.path} status=${result.status} correlation=${response.headers()['x-correlation-id'] ?? 'unavailable'}`)
    }
  })
  if(coldOnly)page.on('requestfailed',request=>{
    if(request.url().startsWith(`${gateway}/api/`) && request.method()==='GET') {
      initialResponses.push({path:new URL(request.url()).pathname,status:0})
      console.log(`FIRST LOGIN ${new URL(request.url()).pathname} network failure`)
    }
  })
  page.on('request',r=>{if(r.url().startsWith(`${gateway}/api/`))authorization=r.headers().authorization ?? authorization})
  await page.goto(`${app}/clientes`)
  await page.getByRole('button',{name:'Login',exact:true}).click()
  await page.getByLabel(/Username|Utilizador|Email/i).fill(username)
  await page.locator('input[name="password"]').fill(password)
  await page.getByRole('button',{name:/Sign In|Entrar|Iniciar sessão/i}).click()
  await page.waitForURL(url=>url.origin===app,{timeout:30000})
  if(coldOnly) {
    // Vite/HMR and frontend retries need not become idle. Observe the initial
    // three resources directly; retain failures even if the UI retries later.
    const expected=['/api/customers','/api/reference-data/professional-categories','/api/reference-data/account-profiles']
    const deadline=Date.now()+45000
    while(!expected.every(path=>initialResponses.some(result=>result.path===path)) && Date.now()<deadline)
      await new Promise(resolve=>setTimeout(resolve,100))
    assert(expected.every(path=>initialResponses.some(result=>result.path===path)),'All initial resources responded')
    assert(initialResponses.length>0,'Authenticated initial requests observed')
    assert(initialResponses.every(result=>result.status===200),'First login must succeed without retries or warm-up')
    console.log('PASS cold login: all initial API responses successful; no test retries or business writes')
  } else {
  await page.getByRole('button',{name:'+ Novo',exact:true}).click()
  const dialog=page.getByRole('dialog',{name:'Novo cliente'})
  assert.equal(await dialog.getByLabel('Agência',{exact:false}).inputValue(),'LTFT')
  assert.equal(await dialog.locator('option[value="LTFT01"],option[value="LTFT02"]').count(),0)
  await page.screenshot({path:`${root}/work/runtime/ltft-customer-form.png`})
  await dialog.getByRole('button',{name:'Cancelar',exact:true}).click()
  assert(authorization)
  // Health checks do not cover the authenticated JML path. Wait on a read-only request;
  // never retry POSTs, whose outcome could be ambiguous after a timeout.
  for(let attempt=0; ; attempt++) {
    const ready=await api('/customers?size=1')
    if(ready.status===200)break
    if(attempt===3 || ready.status<500)assert.fail(`Authenticated readiness HTTP ${ready.status}`)
    console.log(`Readiness retry: HTTP ${ready.status} (no write retried)`)
    await new Promise(resolve=>setTimeout(resolve,1000))
  }
  const customer=i=>({shippingName:`${marker}_${i}`,agency:'LTFT',address:'Rua de teste',postalCode:'1000-001',locality:'Lisboa',country:'PT',billingCountry:'GB',vatNumber:`E2E${suffix}${i}`,customerType:'COMPANY',currency:'EUR',billingReference:marker,active:false})
  const results=await Promise.all([api('/customers','POST',customer(1)),api('/customers','POST',customer(2))])
  for(const r of results)assert.equal(r.status,201,'Customer creation')
  const customers=await Promise.all(results.map(r=>r.json()))
  assert.notEqual(customers[0].customerCode,customers[1].customerCode,'Concurrent unique counter')
  for(const c of customers) {
    assert.equal(c.agency,'LTFT');assert.match(c.customerCode,/^[0-9]{6}$/)
    const saved=await (await api(`/customers/${c.id}`)).json();assert.equal(saved.customerCode,c.customerCode)
    const update=await api(`/customers/${c.id}`,'PUT',{...customer(1),vatNumber:c.vatNumber,shippingName:c.shippingName,customerCode:c.customerCode,abbreviation:'UPDATED'})
    assert.equal(update.status,200)
    assert.equal((await update.json()).customerCode,c.customerCode)
  }
  for(const agency of ['LTFT01','LTFT02'])assert.equal((await api('/customers','POST',{...customer(3),agency})).status,400)
  assert.equal((await api('/service-groups','POST',{id:marker,designation:marker})).status,201)
  const service={identity:{code:marker,designation:marker,groupId:marker,transportType:'SMALL_VOLUMES',active:true},transit:{urgency:1,zones:[]},pricing:{priceCalculationRule:'WEIGHT',salesCalculationRule:'DEFAULT',vatMode:'AUTO'},limits:{packageLimits:[]},schedule:{pickupDays:[],deliveryDays:[]},pickupRules:{},characteristics:{},additionalServices:{},definitions:{},restrictions:{exclusiveCustomerIds:[],blockedAgencies:['LTFT']}}
  const response=await api('/operational-services','POST',service);assert.equal(response.status,201)
  const savedService=await response.json()
  assert.deepEqual((await (await api(`/operational-services/${savedService.id}`)).json()).restrictions.blockedAgencies,['LTFT'])
  assert.equal((await api('/operational-services','POST',{...service,identity:{...service.identity,code:`${marker}_OLD`},restrictions:{exclusiveCustomerIds:[],blockedAgencies:['LTFT02']}})).status,400)
  console.log('PASS LTFT browser/API: single agency; concurrent unique customer codes; reload/update preserves codes; old agencies rejected; operational restriction persists')
  }
} catch(error) {
  if(page)await page.screenshot({path:`${root}/work/runtime/ltft-agency-failure.png`,fullPage:true}).catch(()=>{})
  throw error
} finally {
  if(browser)await browser.close()
  try {
    assert(/^E2E_AGENCY_[A-F0-9]{16}$/.test(marker))
    const clean=(service,query)=>{const env=config.services[service].environment;execFileSync('docker',[...compose,'exec','-T',service,'psql','-U',env.POSTGRES_USER,'-d',env.POSTGRES_DB,'-v','ON_ERROR_STOP=1','-c',query],{cwd:root,stdio:['ignore','pipe','pipe'],timeout:20000})}
    clean('customer-postgres',`BEGIN; DELETE FROM customers WHERE billing_reference='${marker}'; DELETE FROM recipients WHERE designation IN ('${marker}_1','${marker}_2'); COMMIT;`)
    clean('catalog-postgres',`BEGIN; DELETE FROM operational_services WHERE group_id='${marker}' AND created_by='${username}'; DELETE FROM service_groups WHERE id='${marker}' AND created_by='${username}'; COMMIT;`)
  } finally {if(userId)await admin(`/users/${userId}`,await adminToken(),{method:'DELETE'})}
  console.log('Temporary agency test data removed; no existing customer codes changed')
}
