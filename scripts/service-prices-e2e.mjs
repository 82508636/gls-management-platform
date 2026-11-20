import {assertTestIsolation} from './assert-test-isolation.mjs'
assertTestIsolation()
// Local-only browser/API test. All writes use one random marker and are removed in finally.
import assert from 'node:assert/strict'
import {execFileSync} from 'node:child_process'
import {createRequire} from 'node:module'
import {randomBytes} from 'node:crypto'
import {fileURLToPath} from 'node:url'
const root=fileURLToPath(new URL('../',import.meta.url)),compose=['compose','-f','compose.yaml','-f','compose.test.yaml']
const config=JSON.parse(execFileSync('docker',[...compose,'config','--format','json'],{cwd:root,encoding:'utf8',stdio:['ignore','pipe','pipe']}))
assert.equal(config.name,'gls-management-platform-test')
const {chromium}=createRequire(new URL('../work/e2e-runtime/package.json',import.meta.url))('playwright')
const suffix=randomBytes(8).toString('hex'),marker='SHIP_E2E_'+suffix.toUpperCase(),username='e2e-shipment-'+suffix,password='Test-'+randomBytes(20).toString('hex')+'!Aa1'
const app='http://localhost:5173',gateway='http://localhost:8090',kc='http://localhost:8180'
let userId,browser,page,bearer
async function adminToken(){
 const env=config.services.keycloak.environment
 const r=await fetch(kc+'/realms/master/protocol/openid-connect/token',{method:'POST',headers:{'Content-Type':'application/x-www-form-urlencoded'},body:new URLSearchParams({client_id:'admin-cli',grant_type:'password',username:env.KC_BOOTSTRAP_ADMIN_USERNAME,password:env.KC_BOOTSTRAP_ADMIN_PASSWORD}),signal:AbortSignal.timeout(30000)})
 assert.equal(r.status,200);return (await r.json()).access_token
}
async function admin(path,token,init={}){const r=await fetch(kc+'/admin/realms/ltft'+path,{...init,headers:{Authorization:'Bearer '+token,'Content-Type':'application/json'},signal:AbortSignal.timeout(30000)});assert(r.ok);return r}
async function api(path,method='GET',body,expected=200){
 const r=await fetch(gateway+'/api'+path,{method,headers:{Authorization:bearer,'Content-Type':'application/json'},body:body===undefined?undefined:JSON.stringify(body),signal:AbortSignal.timeout(30000)})
 assert.equal(r.status,expected,path+' HTTP status');return r.status===204?null:r.json()
}
function clean(service,sql){const env=config.services[service].environment;execFileSync('docker',[...compose,'exec','-T',service,'psql','-U',env.POSTGRES_USER,'-d',env.POSTGRES_DB,'-v','ON_ERROR_STOP=1','-c',sql],{cwd:root,stdio:['ignore','pipe','pipe'],timeout:30000})}
async function clickResponse(button,path,method='POST'){
 const response=page.waitForResponse(r=>r.url()===gateway+'/api'+path&&r.request().method()===method,{timeout:60000}).catch(e=>e)
 await button.click();const r=await response;if(r instanceof Error)throw r;assert(r.ok(),path+' HTTP '+r.status());return r.json()
}
async function chooseCustomer(dialog){await dialog.getByLabel('Pesquisar cliente',{exact:true}).fill(marker);await dialog.getByRole('button',{name:new RegExp(marker)}).click()}
try{
 const token=await adminToken(),created=await admin('/users',token,{method:'POST',body:JSON.stringify({username,enabled:true,emailVerified:true,email:username+'@example.test',firstName:'E2E',lastName:'Shipments',credentials:[{type:'password',value:password,temporary:false}]})})
 userId=created.headers.get('location').split('/').pop()
 await admin('/users/'+userId+'/role-mappings/realm',token,{method:'POST',body:JSON.stringify([await(await admin('/roles/ADMIN',token)).json()])})
 browser=await chromium.launch({headless:true,executablePath:'C:/Program Files/Google/Chrome/Application/chrome.exe'})
 page=await browser.newPage({viewport:{width:1600,height:1000}});page.setDefaultTimeout(30000)
 page.on('request',r=>{if(r.url().startsWith(gateway+'/api/')&&r.headers().authorization)bearer=r.headers().authorization})
 await page.goto(app+'/envios');await page.getByRole('button',{name:'Login',exact:true}).click()
 await page.getByLabel(/Username|Utilizador|Email/i).fill(username);await page.locator('input[name=password]').fill(password);await page.getByRole('button',{name:/Sign In|Entrar|Iniciar sessão/i}).click()
 await page.waitForURL(url=>url.origin===app,{timeout:60000});await page.getByRole('button',{name:'+ Novo',exact:true}).waitFor({timeout:60000})
 assert(bearer,'Authenticated request captured')
 // Warm authenticated reads sequentially before mutations. Never retry a write:
 // a gateway timeout does not establish whether a POST committed downstream.
 for(const path of ['/service-groups','/pricing/plans','/customers','/shipments']){
  let ready=false
  for(let attempt=0;attempt<3&&!ready;attempt++){
   const response=await fetch(gateway+'/api'+path,{headers:{Authorization:bearer},signal:AbortSignal.timeout(30000)})
   ready=response.ok
   if(!ready&&response.status<500)throw Error('Readiness '+path+' HTTP '+response.status)
  }
  assert(ready,'Authenticated API ready: '+path)
 }

 const group=await api('/service-groups','POST',{id:marker,designation:marker},201)
 const zone=await api('/billing/zones','POST',{code:marker,designation:marker,zoneType:'DESTINATION_POSTAL_CODES',country:'PT',postalCodePatterns:['4620']},201)
 const service=await api('/operational-services','POST',{
 identity:{code:marker,designation:marker,groupId:group.id,transportType:'SMALL_VOLUMES',active:true},
 transit:{urgency:3,zones:[{billingZoneId:zone.id}]},
 pricing:{priceCalculationRule:'WEIGHT',salesCalculationRule:'DEFAULT',vatMode:'AUTO',priceByBracket:true},
 limits:{packageLimits:[]},schedule:{pickupDays:[],deliveryDays:[]},pickupRules:{},characteristics:{},additionalServices:{},definitions:{},restrictions:{exclusiveCustomerIds:[],blockedAgencies:[]}
 },201)
 assert((await api('/operational-services/eligible?country=PT&postalCode=4620-675')).some(s=>s.id===service.id))
 assert(!(await api('/operational-services/eligible?country=ES&postalCode=4620-675')).some(s=>s.id===service.id))
 assert(!(await api('/operational-services/eligible?country=PT&postalCode=1000-001')).some(s=>s.id===service.id))
 const plan=await api('/pricing/plans','POST',{code:marker,designation:marker,version:1,validFrom:'2026-01-01',currency:'EUR',fuelSurchargePercent:0,vatPercent:23},201)
 const grid={revision:0,rows:[{weight:2,prices:{[service.id]:5}},{weight:5,prices:{[service.id]:null}}],extraPrices:{},extraStepKg:1}
 const saved=await api('/pricing/plans/'+plan.id+'/service-prices/'+group.id,'PUT',grid)
 assert.equal(saved.revision,1)
 await api('/pricing/plans/'+plan.id+'/service-prices/'+group.id,'PUT',grid,409)
 assert.equal((await api('/pricing/plans/'+plan.id+'/service-prices'))[0].grid.rows[1].prices[service.id],null)
 await api('/pricing/plans/'+plan.id+'/routes','POST',{},403)
 await api('/pricing/plans/'+plan.id+'/status','PATCH',{status:'ACTIVE'})
 await api('/pricing/plans/'+plan.id+'/service-prices/'+group.id,'PUT',{...grid,revision:1},409)
 const customer=await api('/customers','POST',{shippingName:marker,agency:'LTFT',address:'Rua Recolha',postalCode:'1000-001',locality:'Lisboa',country:'PT',billingCountry:'GB',vatNumber:suffix.toUpperCase(),customerType:'COMPANY',currency:'EUR',billingReference:marker,active:true},201)
 const shipment={customerId:customer.id,pricingPlanId:plan.id,routeCode:marker,shipmentDate:'2026-10-07',parcelCount:1,actualWeightKg:1,paymentStatus:'PENDING',recipient:{designation:marker+'_DEST',address:'Rua destino',postalCode:'1000-001',locality:'Destino',country:'PT'}}
 await api('/shipments','POST',shipment,400)
 shipment.recipient.postalCode='4620-675'
 shipment.actualWeightKg=3
 await api('/shipments','POST',shipment,400)
 shipment.actualWeightKg=1
 const createdShipment=await api('/shipments','POST',shipment,201)
 assert.equal(createdShipment.total,6.15)
 await api('/operational-services/'+service.id+'/status','PATCH',{active:false})
 assert(!(await api('/operational-services/eligible?country=PT&postalCode=4620-675')).some(s=>s.id===service.id))
 await api('/shipments','POST',shipment,400)
 console.log('PASS real APIs: destination country/postcode, service inactive, grids persisted, blank price rejected, optimistic conflict, active immutable, route creation denied, valid shipment calculated')
}catch(e){if(page)await page.screenshot({path:root+'/work/runtime/shipments-e2e-failure.png',fullPage:true}).catch(()=>{});throw e}
finally{
 if(browser)await browser.close()
 assert(/^SHIP_E2E_[A-F0-9]{16}$/.test(marker));assert(/^e2e-shipment-[a-f0-9]{16}$/.test(username))
 try{
   clean('shipment-postgres',`BEGIN; DELETE FROM collection_requests WHERE created_by='${username}'; DELETE FROM shipments WHERE created_by='${username}'; COMMIT;`)
   clean('catalog-postgres',`BEGIN; DELETE FROM operational_services WHERE code='${marker}'; DELETE FROM billing_zones WHERE code='${marker}'; DELETE FROM service_groups WHERE id='${marker}'; COMMIT;`)
   clean('pricing-postgres',`DELETE FROM pricing_plans WHERE code='${marker}';`)
   clean('customer-postgres',`BEGIN; DELETE FROM customers WHERE billing_reference='${marker}'; DELETE FROM recipients WHERE designation IN ('${marker}','${marker}_DEST'); COMMIT;`)
 }finally{if(userId)await admin('/users/'+userId,await adminToken(),{method:'DELETE'})}
 console.log('Only this run’s test records and account removed; audit and sequence gaps preserved')
}
