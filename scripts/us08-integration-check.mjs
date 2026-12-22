import {assertTestIsolation} from './assert-test-isolation.mjs'
assertTestIsolation()
// Local integration: isolated records only; no changes to existing customer tariffs.
import {execFileSync} from 'node:child_process'
import {createRequire} from 'node:module'
import {randomBytes,randomUUID,randomInt} from 'node:crypto'
import {fileURLToPath} from 'node:url'
import assert from 'node:assert/strict'
import {checkShipmentFilters} from './us12-filter-check.mjs'
import {checkCollections} from './us13-collection-check.mjs'
const root=fileURLToPath(new URL('../',import.meta.url)),compose=['compose','-f','compose.yaml','-f','compose.test.yaml']
const config=JSON.parse(execFileSync('docker',[...compose,'config','--format','json'],{cwd:root,encoding:'utf8',stdio:['ignore','pipe','pipe']}));assert.equal(config.name,'gls-management-platform-test')
const {chromium}=createRequire(new URL('../frontend/package.json',import.meta.url))('playwright')
const suffix=randomBytes(8).toString('hex'),name=`US08 TEST ${suffix}`,code=`US08_${suffix}`,username=`e2e-us08-${suffix}`,password=`Test-${randomBytes(20).toString('base64url')}!aA1`
const kc='http://localhost:8180',app='http://localhost:5173',api='http://localhost:8090/api',day=new Date().toLocaleDateString('sv-SE')
let adminToken,access,userId,browser,page,customer,plan,fee,shipment,group,zone,testService
async function renewAdmin(){const env=config.services.keycloak.environment;const r=await fetch(kc+'/realms/master/protocol/openid-connect/token',{method:'POST',body:new URLSearchParams({client_id:'admin-cli',grant_type:'password',username:env.KC_BOOTSTRAP_ADMIN_USERNAME,password:env.KC_BOOTSTRAP_ADMIN_PASSWORD}),signal:AbortSignal.timeout(60000)});assert.equal(r.status,200);adminToken=(await r.json()).access_token}
async function admin(path,init={}){const run=()=>fetch(kc+'/admin/realms/ltft'+path,{...init,headers:{Authorization:`Bearer ${adminToken}`,'Content-Type':'application/json'},signal:AbortSignal.timeout(60000)});let r=await run();if(r.status===401){await renewAdmin();r=await run()}assert.ok(r.ok,`Admin status ${r.status}`);return r}
async function call(path,method='GET',body,expected=200){
 const headers={Authorization:access,'Content-Type':'application/json',...(method==='GET'?{}:{'Idempotency-Key':randomUUID()})},payload=body===undefined?undefined:JSON.stringify(body)
 let r=await fetch(api+path,{method,headers,body:payload,signal:AbortSignal.timeout(120000)})
 if(r.status===504&&headers['Idempotency-Key']){
  const deadline=Date.now()+90000
  do{await new Promise(resolve=>setTimeout(resolve,2000));r=await fetch(api+path,{method,headers:{...headers,'Idempotency-Status':'true'},body:payload,signal:AbortSignal.timeout(120000)})}while((r.status===202||r.status===504)&&Date.now()<deadline)
  if(r.status===expected)console.log(`PASS: resultado de ${method} ${path} recuperado após timeout sem nova gravação`)
 }
 assert.equal(r.status,expected,`${method} ${path}`);return r.status===204?null:r.json()
}
function sql(service,query){return execFileSync('docker',[...compose,'exec','-T',service+'-postgres','psql','-v','ON_ERROR_STOP=1','-U',service,'-d',service,'-tAc',query],{cwd:root,encoding:'utf8',stdio:['ignore','pipe','pipe']}).trim()}
try{
 await renewAdmin();const user=await admin('/users',{method:'POST',body:JSON.stringify({username,enabled:true,emailVerified:true,email:username+'@example.test',firstName:'US08',lastName:'Test',credentials:[{type:'password',value:password,temporary:false}]})});userId=user.headers.get('location').split('/').pop()
 const role=await(await admin('/roles/ADMIN')).json();await admin(`/users/${userId}/role-mappings/realm`,{method:'POST',body:JSON.stringify([role])})
 browser=await chromium.launch({headless:true,executablePath:process.env.PLAYWRIGHT_EXECUTABLE_PATH || (process.platform==='win32'?'C:/Program Files/Google/Chrome/Application/chrome.exe':undefined)});page=await browser.newPage();page.setDefaultTimeout(120000)
 page.on('requestfailed',r=>console.error('Pedido de teste falhou:',new URL(r.url()).pathname,r.failure()?.errorText))
 page.on('console',m=>{if(m.type()==='error')console.error('Erro do navegador:',m.text().replace(/Bearer\s+\S+/g,'Bearer [redacted]').slice(0,500))})
 // CDP may omit postData for fetch(Request) streaming uploads. Capture the actual
 // Request clone in this isolated test page instead of replaying a null body.
 if(process.env.LTFT_TEST_SKIP_FETCH_CAPTURE!=='1')await page.addInitScript(()=>{
   const original=window.fetch.bind(window);window.shipmentTestRequests=[]
   window.fetch=async(input,init)=>{const request=new Request(input instanceof Request?input.clone():input,init)
     if(new URL(request.url).pathname.includes('/shipments')&&['POST','PUT'].includes(request.method))window.shipmentTestRequests.push({url:request.url,method:request.method,body:await request.clone().text(),headers:Object.fromEntries(request.headers.entries())})
     return original(input,init)
   }
 })
 page.on('request',r=>{if(r.url().startsWith(api)&&r.headers().authorization)access=r.headers().authorization})
 await page.goto(app+'/clientes');await page.getByRole('button',{name:'Login',exact:true}).click();await page.locator('input[name="username"]').fill(username);await page.locator('input[name="password"]').fill(password);await page.getByRole('button',{name:/Sign In|Entrar|Iniciar sessão/i}).click();await page.getByRole('heading',{name:'Clientes',exact:true}).waitFor()
 assert.ok(access);console.log('PASS real SSO')
 // Keep the authenticated browser context and its real session, but stop the
 // clients page's background recovery requests while test fixtures are set up.
 // The real application is loaded again below for the shipment UI workflow.
 await page.goto('about:blank')
 if(['1','empty'].includes(process.env.LTFT_TEST_SUPPLIER_CUTOVER)){
  // Exercise both gateway aliases; stale gateway images lacking the explicit
  // service route must fail rather than producing a misleading cutover pass.
  const carriers=await call('/supplier-service/carriers')
  const legacyCarriers=await call('/operational-services/carriers')
  assert.deepEqual(carriers,legacyCarriers,'As rotas de transportadores devem usar o mesmo serviço')
  console.log('PASS cutover: rotas explícita e legada de transportadores')
 }
 const first='5'+String(randomInt(1000000,10000000)),sum=[...first].reduce((n,c,i)=>n+Number(c)*(9-i),0),check=11-sum%11,vat=first+(check>=10?0:check)
 customer=await call('/customers','POST',{shippingName:name,agency:'LTFT',address:'US08 test address',postalCode:'4620-675',locality:'Lousada',country:'PT',billingCountry:'PT',vatNumber:vat,customerType:'COMPANY',currency:'EUR'},201)
 await call(`/customers/${customer.id}/status`,'PATCH',{active:true})
 group=await call('/service-groups','POST',{id:code.toUpperCase(),designation:name},201)
 zone=await call('/billing/zones','POST',{code:code.toUpperCase(),designation:name,zoneType:'DESTINATION_POSTAL_CODES',country:'PT',postalCodePatterns:['4620']},201)
 testService=await call('/operational-services','POST',{identity:{code:code.toUpperCase(),designation:name,groupId:group.id,transportType:'SMALL_VOLUMES',active:true},transit:{urgency:3,zones:[{billingZoneId:zone.id}]},pricing:{priceCalculationRule:'WEIGHT',salesCalculationRule:'DEFAULT',vatMode:'AUTO',priceByBracket:true},limits:{packageLimits:[]},schedule:{pickupDays:[],deliveryDays:[]},pickupRules:{},characteristics:{},additionalServices:{},definitions:{},restrictions:{exclusiveCustomerIds:[],blockedAgencies:[]}},201)
 const eligible=await call(`/operational-services/eligible?country=PT&postalCode=4620-675&customerId=${customer.id}`)
 const service=eligible.find(s=>s.id===testService.id&&s.active);assert.ok(service,'O serviço de teste deve cobrir o destino final')
 assert.ok(!(await call(`/operational-services/eligible?country=PT&postalCode=1000-001&customerId=${customer.id}`)).some(s=>s.id===testService.id),'O serviço não deve cobrir um destino fora da zona')
 plan=await call('/pricing/plans','POST',{code,designation:name,version:1,validFrom:day,validTo:day,currency:'EUR',fuelSurchargePercent:99,vatPercent:23},201)
 await call(`/pricing/customers/${customer.id}/plan`,'PUT',{planId:plan.id,revision:0})
 await call(`/pricing/plans/${plan.id}/service-prices/${service.groupId}`,'PUT',{revision:0,rows:[{weight:5,prices:{[service.id]:1}},{weight:10,prices:{[service.id]:2.06}}],extraPrices:{},extraStepKg:1})
 fee=await call('/additional-fees','POST',{code,internalName:name,customerName:'Taxa US08',feeType:'FUEL',vat:'AUTO',active:true,displayOrder:0,priceRules:[{serviceId:null,supplier:null,billingZoneId:null,price:7,priceUnit:'PERCENT',calculation:'SHIPMENT',every:1,discountUnit:'EUR',vat:'AUTO'}],conditionMatch:'ALL',conditions:[],quickMenus:['SHIPMENTS','COLLECTIONS','CUSTOMER_AREA'].map(context=>({context,enabled:false,inputType:'CHECKBOX',info:''})),customerSpecificPrice:false},201)
 if(process.env.LTFT_TEST_SUPPLIER_CUTOVER==='1'){
  assert.equal(sql('pricing',`select count(*) from additional_fees where id='${fee.id}' and code='${code.toUpperCase()}'`),'1','Taxa do envio na base de preços')
  assert.equal(sql('catalog',`select count(*) from additional_fees where id='${fee.id}'`),'0','Taxa não é gravada no catálogo')
  console.log('PASS cutover: taxa do envio pertence apenas à base de preços')
 }
 await call(`/pricing/plans/${plan.id}/fee`,'PUT',{feeId:fee.id,validFrom:day,validTo:day,revision:0})
 const input={customerId:customer.id,routeCode:service.code,country:'PT',postalCode:'4620-675',shipmentDate:day,actualWeightKg:6,parcelCount:1}
 const quote=await call(`/pricing/customers/${customer.id}/quote`,'POST',input)
 assert.equal(quote.subtotal,2.06);assert.equal(quote.breakdown.bracketLimitKg,10);assert.equal(quote.breakdown.feeAmount,0.14);assert.equal(quote.total,2.71)
 const request={customerId:customer.id,pricingPlanId:plan.id,routeCode:service.code,shipmentDate:day,parcelCount:1,actualWeightKg:6,paymentStatus:'PENDING',recipient:{code:'DEST_'+suffix,designation:name+' DEST',address:'US08 destination',postalCode:'4620-675',locality:'Lousada',country:'PT'},expectedPrice:{planId:plan.id,planVersion:1,subtotal:2.06,vat:0.51,total:2.71,currency:'EUR'},formDetails:{version:1,notes:'US08 snapshot'}}
 await page.goto(app+'/envios');await page.getByRole('button',{name:'+ Novo',exact:true}).click()
 await page.getByPlaceholder('Código, nome ou NIF').fill(name);await page.getByRole('option',{name:new RegExp(name)}).click()
 const pickup=page.getByRole('region',{name:'Local de recolha'});assert.equal(await pickup.getByLabel('Morada',{exact:true}).inputValue(),'US08 test address')
 const delivery=page.getByRole('region',{name:'Local de entrega'})
 await delivery.getByLabel('Entidade',{exact:true}).fill(name+' DEST');await delivery.getByLabel('Morada',{exact:true}).fill('US08 destination')
 await delivery.getByLabel('Localidade',{exact:true}).fill('Lousada');await delivery.getByLabel('Código postal',{exact:true}).fill('4620-675')
 // Both outcomes are valid with an incomplete reference; wait for the actual
 // UI/backend response rather than assuming test databases contain the prefix.
 await page.getByText(/Prefixo 4620 (?:encontrado|não encontrado) na referência/).waitFor({timeout:60000})
 console.log('PASS interface de validação postal: prefixo 4620 consultado sem confundir ausência com código inválido')
 await page.getByLabel('Serviço',{exact:true}).selectOption(service.id);await page.getByLabel('Peso total (kg)',{exact:true}).fill('6')
 await page.getByLabel('Observações de entrega',{exact:true}).fill('US08 snapshot')
 await page.getByLabel('Referência',{exact:true}).fill('REF-US10')
 await page.getByLabel('Referência 2',{exact:true}).fill('REF2-US10')
 await page.getByLabel('Entrega',{exact:true}).fill(day)
 await page.getByLabel('Notas internas',{exact:true}).fill('Nota interna US10')
 await page.getByLabel('E-mail',{exact:true}).check();await page.getByLabel('E-mail para notificação',{exact:true}).fill('teste@example.test')
 await page.getByLabel('SMS',{exact:true}).check();await page.getByLabel('Telefone para SMS',{exact:true}).fill('+351 900 000 000')
 await page.getByRole('button',{name:'Mercadoria',exact:true}).click()
 await page.getByLabel('description 1',{exact:true}).fill('Mercadoria US10')
 await page.getByLabel('weight 1',{exact:true}).fill('6')
 await page.getByLabel('length 1',{exact:true}).fill('42')
 await page.getByLabel('width 1',{exact:true}).fill('30')
 await page.getByLabel('height 1',{exact:true}).fill('6')
 await page.getByRole('button',{name:'Despesas',exact:true}).click()
 await page.getByLabel('Descrição da despesa 1',{exact:true}).fill('Portagem US10')
 await page.getByLabel('Subtotal da despesa 1',{exact:true}).fill('10.50')
 await page.getByRole('button',{name:'Expedição',exact:true}).click()
 await page.getByText('Total 2,71 €',{exact:true}).waitFor()
 const created=page.waitForResponse(r=>new URL(r.url()).pathname.endsWith('/shipments/complete')&&r.request().method()==='POST'&&r.status()===201,{timeout:120000})
 await page.getByRole('button',{name:'Gravar',exact:true}).click();const createdResponse=await created;assert.equal(createdResponse.status(),201,'Create complete shipment');shipment=await createdResponse.json()
 const captured=await page.evaluate(()=>window.shipmentTestRequests.find(r=>r.url.endsWith('/shipments/complete')));assert.ok(captured?.body)
 const submitted=JSON.parse(captured.body)
 const operationKey=captured.headers['idempotency-key'];assert.ok(operationKey)
 const replay=await fetch(api+'/shipments/complete',{method:'POST',headers:{Authorization:access,'Content-Type':captured.headers['content-type'],'Idempotency-Key':operationKey},body:captured.body})
 assert.equal(replay.status,201,`Replay: ${replay.status}, state=${replay.headers.get('x-operation-state')}, contentType=${createdResponse.request().headers()['content-type']}`);assert.equal((await replay.json()).id,shipment.id)
 await call('/shipments/complete','POST',{...submitted,formDetails:{...submitted.formDetails,pickup:null,noPickup:false}},400)
 assert.equal(shipment.subtotal,quote.subtotal);assert.equal(shipment.total,quote.total);assert.equal(shipment.priceBreakdown.feeId,fee.id);assert.equal(shipment.formDetails.deliveryNotes,'US08 snapshot')
 assert.equal(sql('shipment',`select total from shipments where id='${shipment.id}' and customer_id='${customer.id}'`),'2.71')
 assert.equal(shipment.totalCosts,0);assert.equal(shipment.gain,2.06);assert.equal(shipment.costsStatus,'TEMPORARY_ZERO')
 assert.equal(shipment.formDetails.reference,'REF-US10');assert.equal(shipment.formDetails.reference2,'REF2-US10')
 assert.equal(shipment.formDetails.driverName,null);assert.equal(shipment.formDetails.vehicleRegistration,null)
 assert.equal(shipment.formDetails.goods[0].description,'Mercadoria US10')
 assert.equal(Number(shipment.formDetails.expenses[0].subtotal),10.5)
 assert.equal(shipment.formDetails.internalNotes,'Nota interna US10')
 assert.equal(shipment.formDetails.notificationEmail,'teste@example.test');assert.equal(shipment.formDetails.notificationPhone,'+351 900 000 000')
 if(process.argv.includes('--dashboard'))await (await import('./operational-dashboard-e2e.mjs')).checkOperationalDashboard({call,sql,shipment,browser,app,api,admin,day})
 if(process.argv.includes('--legacy'))sql('shipment',`update shipments set edit_request=null where id='${shipment.id}' and customer_id='${customer.id}'`)
 const listed=await call('/shipments?query='+encodeURIComponent(name))
 if(process.argv.includes('--filters'))await checkShipmentFilters({sql,call,page,shipment,customer,prefix:'US12_'+suffix})
 if(process.argv.includes('--collections'))await checkCollections({sql,call,page,customer,service,name,access,submitted,originalShipmentId:shipment.id})
 const persisted=listed.content.find(s=>s.id===shipment.id)
 assert.equal(persisted.gain,2.06);assert.equal(persisted.totalCosts,0)
 await page.reload();await page.getByRole('region',{name:'Lista de envios'}).waitFor({timeout:60000})
 await page.getByLabel('Pesquisar envios').fill(name);await page.getByRole('button',{name:'Pesquisar',exact:true}).click()
 const afterRefresh=await call('/shipments/'+shipment.id);assert.equal(afterRefresh.total,2.71);assert.equal(afterRefresh.formDetails.pickup.address,'US08 test address');assert.equal(afterRefresh.recipientPostalCode,'4620-675');assert.equal(afterRefresh.formDetails.notificationEmail,'teste@example.test')
 await page.getByRole('button',{name:shipment.shipmentNumber,exact:true}).click()
 const finances=page.locator('[aria-label="Custos e ganho"]')
 await finances.waitFor()
 assert.match(await finances.textContent(),/Custos: 0,00/)
 assert.match(await finances.textContent(),/Ganho: 2,06/)
 await page.getByRole('region',{name:'Dados operacionais guardados'}).getByText('Mercadoria US10',{exact:true}).waitFor()
 await page.getByRole('region',{name:'Dados operacionais guardados'}).getByText('Portagem US10',{exact:true}).waitFor()
 await page.getByRole('region',{name:'Dados operacionais guardados'}).getByText('teste@example.test',{exact:true}).waitFor()
 console.log('PASS US18: recolha, destino, serviço, preço e dados mantidos após atualização da página')
 console.log('NÃO EXECUTADO US18: emissão de guias/etiquetas e processamento ou entrega de notificações não fazem parte deste ensaio')
 await call(`/pricing/plans/${plan.id}/service-prices/${service.groupId}`,'PUT',{revision:1,rows:[{weight:10,prices:{[service.id]:4}}],extraPrices:{},extraStepKg:1})
 const rejected=await call('/shipments','POST',request,400);assert.match(rejected.message,/preço foi alterado/)
 assert.equal(sql('shipment',`select count(*) from shipments where customer_id='${customer.id}'`),'1')
 assert.equal(sql('shipment',`select total from shipments where id='${shipment.id}'`),'2.71')
 console.log('PASS real fee application, bracket, subtotal/VAT/total, persisted snapshot and stale-preview rejection')
 // US11: real editor restores persisted data and recalculates against the updated tariff.
 await page.getByRole('button',{name:'Editar envio',exact:true}).click()
 await page.getByRole('dialog',{name:'Editar Envio '+shipment.shipmentNumber}).waitFor()
 assert.equal(await page.getByLabel('Referência',{exact:true}).inputValue(),'REF-US10')
 assert.equal(await page.getByLabel('Notas internas',{exact:true}).inputValue(),'Nota interna US10')
 assert.equal(await page.getByRole('region',{name:'Local de recolha'}).getByLabel('Morada',{exact:true}).inputValue(),'US08 test address')
 await page.getByRole('button',{name:'Despesas',exact:true}).click()
 assert.equal(await page.getByLabel('Descrição da despesa 1',{exact:true}).inputValue(),'Portagem US10')
 assert.equal(await page.getByLabel('Subtotal da despesa 1',{exact:true}).inputValue(),'10.50')
 await page.getByRole('button',{name:'Expedição',exact:true}).click()
 await page.getByLabel('Notas internas',{exact:true}).fill('Nota atualizada US11')
 await page.getByText('Total 5,26 €',{exact:true}).waitFor()
 if(process.argv.includes('--legacy')){
   assert.equal(await page.getByRole('button',{name:'Gravar',exact:true}).isEnabled(),true)
   assert.equal(await page.getByLabel('Confirmei a cobrança e a quantidade da taxa',{exact:true}).count(),0)
 }
 const edited=page.waitForResponse(r=>new URL(r.url()).pathname.endsWith('/shipments/'+shipment.id)&&r.request().method()==='PUT')
 await page.getByRole('button',{name:'Gravar',exact:true}).click()
 const editResponse=await edited;assert.equal(editResponse.status(),200)
 let current=await editResponse.json();assert.equal(current.revision,1);assert.equal(current.total,5.26);assert.equal(current.shipmentNumber,shipment.shipmentNumber)
 assert.equal(current.formDetails.internalNotes,'Nota atualizada US11')
 assert.equal(current.formDetails.goods[0].description,'Mercadoria US10')
 assert.equal(Number(current.formDetails.expenses[0].subtotal),10.5)
 const capturedEdit=await page.evaluate(()=>window.shipmentTestRequests.find(r=>r.method==='PUT'))
 const stale=await call('/shipments/'+shipment.id,'PUT',{revision:0,shipment:JSON.parse(capturedEdit.body).shipment},409)
 assert.match(stale.message,/alterado/)
 const histories=await call('/shipments/'+shipment.id+'/history')
 assert.equal(histories.length,1);assert.equal(histories[0].changedBy,username);assert.ok(histories[0].changedAt)
 assert.equal(histories[0].before.total,2.71);assert.equal(histories[0].after.total,5.26)
 const notePayload={revision:current.revision,driverName:'Motorista US11',vehicleRegistration:'AA-00-AA',deliveryNotes:'Entrega US11',internalNotes:'Interna US11'}
 const [a,b]=await Promise.all(['A','B'].map(value=>fetch(api+`/shipments/${shipment.id}/notes`,{method:'PUT',headers:{Authorization:access,'Content-Type':'application/json','Idempotency-Key':randomUUID()},body:JSON.stringify({...notePayload,internalNotes:value})})))
 assert.deepEqual([a.status,b.status].sort(),[200,409])
 current=await call('/shipments/'+shipment.id);assert.equal(current.revision,2);assert.equal(current.total,5.26)
 assert.equal((await call('/shipments/'+shipment.id+'/history')).length,2)
 sql('shipment',`update shipments set shipment_status='IN_TRANSIT' where id='${shipment.id}'`)
 await call('/shipments/'+shipment.id+'/notes','PUT',{...notePayload,revision:2},409)
 assert.equal((await call('/shipments/'+shipment.id)).editable,false)
 console.log('PASS US11: persisted form restored, repricing, audit, stale edit and simultaneous edits, lifecycle restriction')
}catch(e){
 console.error('FAIL US08 integration:',e.name,String(e.message).replace(/Bearer\s+\S+/g,'Bearer [redacted]').slice(0,300))
 if(page){const alerts=await page.getByRole('alert').allTextContents().catch(()=>[]);if(alerts.length)console.error('Alertas do formulário de teste:',alerts.join(' | ').slice(0,500));await page.screenshot({path:root+'/work/runtime/us08-failure.png',fullPage:true}).catch(()=>{});console.error('Estado da página:',(await page.locator('body').innerText().catch(()=>'' )).slice(0,2000))}
 process.exitCode=1
}
finally{
 await browser?.close()
 // Recover exact fixture IDs if a gateway timeout hid a successful setup response.
 const feeOwner=process.env.LTFT_TEST_SUPPLIER_CUTOVER==='1'?'pricing':'catalog'
 if(!fee){const id=sql(feeOwner,`select id from additional_fees where code='${code.toUpperCase()}'`);if(id)fee={id}}
 if(!plan){const id=sql('pricing',`select id from pricing_plans where code='${code.toUpperCase()}'`);if(id)plan={id}}
 if(!customer){const id=sql('customer',`select id from customers where shipping_name='${name}'`);if(id)customer={id}}
 if(!shipment&&customer){const id=sql('shipment',`select id from shipments where customer_id='${customer.id}'`);if(id&&!id.includes('\n'))shipment={id}}
 if(shipment)sql('shipment',`delete from shipment_history where shipment_id='${shipment.id}'; delete from shipments where id='${shipment.id}' and customer_id='${customer.id}'`)
 if(customer)sql('pricing',`delete from customer_pricing_plans where customer_id='${customer.id}'`)
 if(plan){sql('pricing',`delete from plan_fee_assignments where plan_id='${plan.id}'; delete from plan_fee_audit where plan_id='${plan.id}'; delete from pricing_plans where id='${plan.id}' and code='${code.toUpperCase()}'`)}
 if(fee)sql(feeOwner,`delete from additional_fees where id='${fee.id}' and code='${code.toUpperCase()}'`)
 sql('catalog',`delete from operational_services where code='${code.toUpperCase()}'; delete from billing_zones where code='${code.toUpperCase()}'; delete from service_groups where id='${code.toUpperCase()}'`)
 if(customer){sql('customer',`delete from customers where id='${customer.id}' and shipping_name='${name}'; delete from recipients where designation in ('${name}','${name} DEST')`)}
 if(userId)await admin(`/users/${userId}`,{method:'DELETE'})
 console.log('Removed own US08 fixtures')
}
