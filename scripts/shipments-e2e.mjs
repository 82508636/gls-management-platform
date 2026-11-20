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
 await page.waitForURL(url=>url.origin===app,{timeout:60000});await page.getByRole('region',{name:'Lista de envios'}).waitFor({timeout:60000})
 const customer=await api('/customers','POST',{shippingName:marker,agency:'LTFT',address:'Rua E2E',postalCode:'1000-001',locality:'Lisboa',country:'PT',billingCountry:'GB',vatNumber:suffix.toUpperCase(),customerType:'COMPANY',currency:'EUR',billingReference:marker,active:true},201)
 const plan=await api('/pricing/plans','POST',{code:marker,designation:marker,version:1,validFrom:'2026-01-01',validTo:null,currency:'EUR',fuelSurchargePercent:0,vatPercent:23},201)
 await api('/pricing/plans/'+plan.id+'/routes','POST',{code:'PT_TEST',designation:'Rota E2E',destinationCountry:'PT',deliveryCommitment:'24h',volumetricFactor:167,maxPieceWeightKg:100,maxCombinedDimensionsCm:500,additionalStepKg:1,additionalStepPrice:1,enabled:true,sortOrder:1,brackets:[{upToWeightKg:100,price:5}]},201)
 await api('/pricing/plans/'+plan.id+'/status','PATCH',{status:'ACTIVE'})
 await page.getByRole('button',{name:'+ Novo',exact:true}).click()
 let dialog=page.getByRole('dialog',{name:'Novo envio',exact:true});await chooseCustomer(dialog)
 await dialog.getByLabel('Tabela de preços',{exact:true}).selectOption(plan.id);await dialog.getByLabel('Rota',{exact:true}).selectOption('PT_TEST')
 await dialog.getByLabel('Designação do destinatário',{exact:true}).fill(marker+'_DEST')
 await dialog.getByLabel('Morada do destinatário',{exact:true}).fill('Rua Destino E2E')
 await dialog.locator('[name=postalCode]').fill('4700-001');await dialog.locator('[name=locality]').fill('Braga')
 await dialog.getByLabel('Peso total (kg)',{exact:true}).fill('2')
 const shipment=await clickResponse(dialog.getByRole('button',{name:'Criar envio',exact:true}),'/shipments')
 assert.equal(shipment.customerId,customer.id);assert.equal(shipment.total,6.15)
 await page.getByLabel('Pesquisar envios',{exact:true}).fill(marker);await page.getByRole('button',{name:'Pesquisar',exact:true}).click()
 await page.getByRole('button',{name:shipment.shipmentNumber,exact:true}).waitFor()
 await page.getByRole('button',{name:/^Filtrar/}).click()
 await page.getByLabel('Filtrar pagamento',{exact:true}).selectOption('PENDING');await page.getByRole('button',{name:'Aplicar filtros'}).click()
 await page.getByRole('button',{name:shipment.shipmentNumber,exact:true}).waitFor()
 assert.equal((await api('/shipments?query='+marker+'&status=DELIVERED')).totalElements,0)
 assert.equal((await api('/shipments?query='+marker+'&minWeight=3')).totalElements,0)
 assert.equal((await api('/shipments?query='+marker+'&country=PT')).totalElements,1)
 assert.equal((await api('/shipments?query='+marker+'&country=ES')).totalElements,0)
 assert.equal((await api('/shipments?query='+marker+'&minParcels=2')).totalElements,0)
 assert.equal((await api('/shipments?query='+marker+'&from=2099-01-01')).totalElements,0)
 assert.equal((await api('/shipments?query='+marker+'&hideFinished=true')).totalElements,1)
 await api('/shipments?from=2026-02-01&to=2026-01-01','GET',undefined,400)
 await page.screenshot({path:root+'/work/runtime/shipments-filters.png',fullPage:true})
 await page.getByRole('button',{name:'Recolhas',exact:true}).click();await page.getByRole('button',{name:'+ Nova recolha',exact:true}).click()
 dialog=page.getByRole('dialog',{name:'Nova recolha',exact:true});await chooseCustomer(dialog)
 for(const [label,value] of Object.entries({'Contacto da recolha':marker,'Telefone da recolha':'900000000','Morada da recolha':'Rua E2E','Código postal da recolha':'1000-001','Localidade da recolha':'Lisboa','Peso da recolha':'2'}))await dialog.getByLabel(label,{exact:true}).fill(value)
 const collection=await clickResponse(dialog.getByRole('button',{name:'Guardar recolha',exact:true}),'/shipments/collections')
 assert.equal(collection.status,'REQUESTED');assert.equal(collection.data.customerId,customer.id)
 await page.getByLabel('Pesquisar recolhas',{exact:true}).fill(marker);await page.getByRole('button',{name:'Pesquisar',exact:true}).click()
 let row=page.locator('tbody tr').filter({hasText:collection.number});await row.waitFor()
 await row.getByRole('button',{name:'Editar',exact:true}).click()
 dialog=page.getByRole('dialog',{name:'Editar recolha '+collection.number,exact:true});await dialog.locator('[name=notes]').fill('Revisto E2E')
 const updated=await clickResponse(dialog.getByRole('button',{name:'Guardar recolha',exact:true}),'/shipments/collections/'+collection.id,'PUT')
 assert.equal(updated.version,1);assert.equal(updated.data.notes,'Revisto E2E')
 await api('/shipments/collections/'+collection.id,'PUT',{version:0,data:collection.data},409)
 page.once('dialog',d=>d.accept());await clickResponse(row.getByRole('button',{name:'Agendar',exact:true}),'/shipments/collections/'+collection.id+'/status')
 await row.getByText('Agendada',{exact:true}).waitFor()
 page.once('dialog',d=>d.accept());const done=await clickResponse(row.getByRole('button',{name:'Recolhida',exact:true}),'/shipments/collections/'+collection.id+'/status')
 assert.equal(done.status,'COLLECTED')
 await api('/shipments/collections/'+collection.id,'PUT',{version:done.version,data:collection.data},409)
 assert.equal((await api('/shipments?query='+marker)).totalElements,1,'Collection must not create another shipment')
 await page.screenshot({path:root+'/work/runtime/collections-page.png',fullPage:true})
 await page.setViewportSize({width:390,height:844});await page.screenshot({path:root+'/work/runtime/collections-mobile.png',fullPage:true})
 console.log('PASS shipment creation, server filters, calculated price, independent collection creation/edit/status, stale version and terminal protection, desktop/mobile')
}catch(e){if(page)await page.screenshot({path:root+'/work/runtime/shipments-e2e-failure.png',fullPage:true}).catch(()=>{});throw e}
finally{
 if(browser)await browser.close()
 assert(/^SHIP_E2E_[A-F0-9]{16}$/.test(marker));assert(/^e2e-shipment-[a-f0-9]{16}$/.test(username))
 try{
   clean('shipment-postgres',`BEGIN; DELETE FROM collection_requests WHERE created_by='${username}'; DELETE FROM shipments WHERE created_by='${username}'; COMMIT;`)
   clean('pricing-postgres',`DELETE FROM pricing_plans WHERE code='${marker}';`)
   clean('customer-postgres',`BEGIN; DELETE FROM customers WHERE billing_reference='${marker}'; DELETE FROM recipients WHERE designation IN ('${marker}','${marker}_DEST'); COMMIT;`)
 }finally{if(userId)await admin('/users/'+userId,await adminToken(),{method:'DELETE'})}
 console.log('Only this run’s test records and account removed; audit and sequence gaps preserved')
}
