import {assertTestIsolation} from './assert-test-isolation.mjs'
assertTestIsolation()
// Local stack only. Uses an existing service read-only; all written records are
// uniquely named fixtures and removed by exact IDs/names in finally.
import {execFileSync} from 'node:child_process'
import {createRequire} from 'node:module'
import {randomBytes,randomUUID,randomInt} from 'node:crypto'
import {fileURLToPath} from 'node:url'
import assert from 'node:assert/strict'
const root=fileURLToPath(new URL('../',import.meta.url)),compose=['compose','-f','compose.yaml','-f','compose.test.yaml']
const config=JSON.parse(execFileSync('docker',[...compose,'config','--format','json'],{cwd:root,encoding:'utf8',stdio:['ignore','pipe','pipe']}));assert.equal(config.name,'gls-management-platform-test')
const {chromium}=createRequire(new URL('../work/e2e-runtime/package.json',import.meta.url))('playwright')
const suffix=randomBytes(8).toString('hex'),name=`US04 TEST ${suffix}`,code=`US04_${suffix}`,username=`e2e-us04-${suffix}`,password=`Test-${randomBytes(20).toString('base64url')}!aA1`
const kc='http://localhost:8180',app='http://localhost:5173',api='http://localhost:8090/api',day='2026-10-12'
let adminToken,access,userId,browser,page,customer,plan,shipment
async function renewAdmin(){const env=config.services.keycloak.environment;const r=await fetch(kc+'/realms/master/protocol/openid-connect/token',{method:'POST',body:new URLSearchParams({client_id:'admin-cli',grant_type:'password',username:env.KC_BOOTSTRAP_ADMIN_USERNAME,password:env.KC_BOOTSTRAP_ADMIN_PASSWORD}),signal:AbortSignal.timeout(60000)});assert.equal(r.status,200);adminToken=(await r.json()).access_token}
async function admin(path,init={}){const run=()=>fetch(kc+'/admin/realms/ltft'+path,{...init,headers:{Authorization:`Bearer ${adminToken}`,'Content-Type':'application/json'},signal:AbortSignal.timeout(60000)});let r=await run();if(r.status===401){await renewAdmin();r=await run()}assert.ok(r.ok,`Admin status ${r.status}`);return r}
async function call(path,method='GET',body,expected=200){const headers={Authorization:access,'Content-Type':'application/json',...(method==='GET'?{}:{'Idempotency-Key':randomUUID()})};for(let attempt=0;attempt<3;attempt++){const r=await fetch(api+path,{method,headers,body:body===undefined?undefined:JSON.stringify(body),signal:AbortSignal.timeout(60000)});if(r.status===503&&attempt<2){await r.text();await new Promise(resolve=>setTimeout(resolve,5000));continue}assert.equal(r.status,expected,`${method} ${path}`);return r.status===204?null:r.json()}}
function sql(service,query){return execFileSync('docker',[...compose,'exec','-T',service+'-postgres','psql','-U',service,'-d',service,'-tAc',query],{cwd:root,encoding:'utf8',stdio:['ignore','pipe','pipe']}).trim()}
try{
 await renewAdmin();const user=await admin('/users',{method:'POST',body:JSON.stringify({username,enabled:true,emailVerified:true,email:username+'@example.test',firstName:'US04',lastName:'Test',credentials:[{type:'password',value:password,temporary:false}]})});userId=user.headers.get('location').split('/').pop()
 const role=await(await admin('/roles/ADMIN')).json();await admin(`/users/${userId}/role-mappings/realm`,{method:'POST',body:JSON.stringify([role])})
 console.log('Temporary test user ready')
 browser=await chromium.launch({headless:true,executablePath:'C:/Program Files/Google/Chrome/Application/chrome.exe'});page=await browser.newPage();page.setDefaultTimeout(60000)
 page.on('request',r=>{if(r.url().startsWith(api)&&r.headers().authorization)access=r.headers().authorization})
 await page.goto(app+'/clientes');await page.getByRole('button',{name:'Login',exact:true}).click();await page.locator('input[name="username"]').fill(username);await page.locator('input[name="password"]').fill(password);await page.getByRole('button',{name:/Sign In|Entrar|Iniciar sessão/i}).click();await page.getByRole('heading',{name:'Clientes',exact:true}).waitFor()
 assert.ok(access);console.log('Authenticated browser ready');await browser.close();browser=null;page=null
 const first='5'+String(randomInt(1000000,10000000)),sum=[...first].reduce((n,c,i)=>n+Number(c)*(9-i),0),check=11-sum%11,vat=first+(check>=10?0:check)
 customer=await call('/customers','POST',{shippingName:name,agency:'LTFT',address:'US04 test address',postalCode:'4620-675',locality:'Lousada',country:'PT',billingCountry:'PT',vatNumber:vat,customerType:'COMPANY',currency:'EUR'},201)
 await call(`/customers/${customer.id}/status`,'PATCH',{active:true})
 const eligible=await call(`/operational-services/eligible?country=PT&postalCode=4620-675&customerId=${customer.id}`)
 const service=eligible.find(s=>s.active);assert.ok(service,'A configured active service covering 4620-675 is required')
 const planData={code,designation:name,version:1,validFrom:day,validTo:day,currency:'EUR',fuelSurchargePercent:0,vatPercent:23}
 plan=await call('/pricing/plans','POST',planData,201)
 const assigned=await call(`/pricing/customers/${customer.id}/plan`,'PUT',{planId:plan.id,revision:0});assert.equal(assigned.planId,plan.id)
 await call(`/pricing/customers/${customer.id}/plan`,'PUT',{planId:plan.id,revision:0},409)
 const grid=price=>({revision:price===10?0:1,rows:[{weight:10,prices:{[service.id]:price}}],extraPrices:{},extraStepKg:1})
 await call(`/pricing/plans/${plan.id}/service-prices/${service.groupId}`,'PUT',grid(10))
 const options=await call(`/pricing/customers/${customer.id}/services?shipmentDate=${day}&country=PT&postalCode=4620-675`);assert.equal(options.table.planId,plan.id);assert.ok(options.services.some(s=>s.id===service.id))
 const input={customerId:customer.id,routeCode:service.code,country:'PT',postalCode:'4620-675',shipmentDate:day,actualWeightKg:2}
 const quote=await call(`/pricing/customers/${customer.id}/quote`,'POST',input);assert.equal(quote.planId,plan.id);assert.equal(quote.total,12.3)
 const preview=await call(`/pricing/customers/${customer.id}/quote?${new URLSearchParams({routeCode:service.code,country:'PT',postalCode:'4620-675',shipmentDate:day,actualWeightKg:'2'})}`);assert.equal(preview.planId,plan.id);assert.equal(preview.total,12.3)
 await call(`/pricing/customers/${customer.id}/quote`,'POST',{...input,planId:randomUUID()},409)
 shipment=await call('/shipments','POST',{customerId:customer.id,pricingPlanId:null,routeCode:service.code,shipmentDate:day,parcelCount:1,actualWeightKg:2,paymentStatus:'PENDING',recipient:{code:'DEST_'+suffix,designation:name+' DEST',address:'US04 destination',postalCode:'4620-675',locality:'Lousada',country:'PT'}},201)
 assert.equal(shipment.pricingPlanId,plan.id);assert.equal(shipment.total,12.3)
 await call(`/pricing/plans/${plan.id}/service-prices/${service.groupId}`,'PUT',grid(20))
 assert.equal((await call(`/pricing/customers/${customer.id}/quote`,'POST',input)).total,24.6)
 assert.equal(sql('shipment',`select total from shipments where id='${shipment.id}' and customer_id='${customer.id}'`),'12.30')
 console.log('PASS real association, stale revision rejection, resolved table, forged table rejection, persisted shipment snapshot unchanged after price edit')
 await call(`/pricing/plans/${plan.id}`,'PUT',{...planData,validFrom:'2026-10-13',validTo:null})
 await call(`/pricing/customers/${customer.id}/quote`,'POST',input,409)
 await call(`/pricing/customers/${customer.id}/plan`,'PUT',{planId:null,revision:assigned.revision})
 const missing=await call(`/pricing/customers/${customer.id}/services?shipmentDate=${day}&country=PT&postalCode=4620-675`,'GET',undefined,409);assert.match(missing.message,/não tem tabela/)
 console.log('PASS outside validity and missing assignment block calculation without fallback')
}catch(e){console.error('FAIL US04:',e.name,String(e.message).replace(/Bearer\s+\S+/g,'Bearer [redacted]').slice(0,300));if(page){console.error('Page path:',new URL(page.url()).pathname);console.error('Headings:',await page.locator('h1,h2').allTextContents());console.error('Alerts:',await page.getByRole('alert').allTextContents())}process.exitCode=1}
finally{
 await browser?.close()
 // Own fixture IDs were obtained directly from successful creation responses.
 if(shipment)sql('shipment',`delete from shipments where id='${shipment.id}' and customer_id='${customer.id}'`)
 if(customer)sql('pricing',`delete from customer_pricing_plans where customer_id='${customer.id}'`)
 if(plan)sql('pricing',`delete from pricing_plans where id='${plan.id}' and code='${code.toUpperCase()}'`)
 if(customer){sql('customer',`delete from customers where id='${customer.id}' and shipping_name='${name}'`);sql('customer',`delete from recipients where designation in ('${name}','${name} DEST')`)}
 if(userId)await admin(`/users/${userId}`,{method:'DELETE'})
 console.log('Removed own US04 fixtures')
}
