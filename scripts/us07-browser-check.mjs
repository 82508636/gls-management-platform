import assert from 'node:assert/strict'
import {createRequire} from 'node:module'
const {chromium}=createRequire(new URL('../work/e2e-runtime/package.json',import.meta.url))('playwright')
const browser=await chromium.launch({headless:true,executablePath:'C:/Program Files/Google/Chrome/Application/chrome.exe'})
try{
 const page=await browser.newPage();page.setDefaultTimeout(60000);const requests=[];let releaseOld,oldStartedResolve
 const oldStarted=new Promise(resolve=>oldStartedResolve=resolve),oldGate=new Promise(resolve=>releaseOld=resolve)
 await page.route('**/api/**',async route=>{
  const url=new URL(route.request().url());let value=[]
  if(url.pathname.endsWith('/customers'))value={content:[{id:'client',customerCode:'1',shippingName:'US07 Cliente',active:true,country:'ES',postalCode:'28001',address:'Recolha Espanha',billingCountry:'FR',billingPostalCode:'75001'}],totalElements:1}
  else if(url.pathname.endsWith('/services')){
   const country=url.searchParams.get('country'),postal=url.searchParams.get('postalCode');requests.push({country,postal})
   if(postal==='1000-001'){oldStartedResolve();await oldGate}
   const id=country==='PT'&&postal==='4620-675'?'pt':country==='ES'&&postal==='28001'?'es':null
   value={table:{planId:'plan',code:'BASE',designation:'Geral',version:1,revision:1},services:id?[{id,code:id,designation:id,active:true},{id:'inactive',code:'off',designation:'Inativo',active:false}]:[]}
  }else if(url.pathname.endsWith('/quote')){
   const body=route.request().postDataJSON();assert.equal(body.customerId,'client')
   const volume=(body.pieces??[]).reduce((n,p)=>n+(Number(p.lengthCm)*Number(p.widthCm)*Number(p.heightCm)*p.quantity/6000),0)
   value={basePrice:10,fuelSurcharge:0,subtotal:10,vat:2.3,total:12.3,currency:'EUR',actualWeightKg:Number(body.actualWeightKg),volumetricWeightKg:volume,chargeableWeightKg:Math.max(Number(body.actualWeightKg),volume)}
  }
  await route.fulfill({contentType:'application/json',body:JSON.stringify(value)}).catch(()=>{})
 })
 await page.route('http://localhost:5173/us07-test',route=>route.fulfill({contentType:'text/html',body:`<div id="root"></div><script type="module">
 import RefreshRuntime from '/@react-refresh';RefreshRuntime.injectIntoGlobalHook(window);window.$RefreshReg$=()=>{};window.$RefreshSig$=()=>type=>type;window.__vite_plugin_react_preamble_installed__=true;
 const {default:React}=await import('/node_modules/.vite/deps/react.js');const {default:DOM}=await import('/node_modules/.vite/deps/react-dom_client.js');const {ShipmentCreate}=await import('/src/ShipmentComposer.tsx');
 const auth={authenticated:true,roles:['ADMIN'],fetch:(input,init)=>fetch(input,init)};DOM.createRoot(document.getElementById('root')).render(React.createElement(ShipmentCreate,{auth,onClose:()=>{},onSaved:()=>{}}));</script>`}))
 await page.goto('http://localhost:5173/us07-test');await page.getByPlaceholder('Código, nome ou NIF').fill('US07');await page.getByRole('option',{name:/US07 Cliente/}).click()
 const delivery=page.getByRole('region',{name:'Local de entrega'}),pickup=page.getByRole('region',{name:'Local de recolha'}),select=page.getByLabel('Serviço',{exact:true})
 assert.equal(await select.isDisabled(),true);assert.equal(requests.length,0)
 await delivery.getByLabel('Código postal',{exact:true}).fill('4620-675');await select.locator('option[value="pt"]').waitFor({state:'attached'});assert.equal(await select.locator('option[value="inactive"]').count(),0)
 await select.selectOption('pt');await pickup.getByLabel('Código postal',{exact:true}).fill('99999');await pickup.getByLabel('País (ISO)').fill('FR');assert.equal(await select.inputValue(),'pt')
 await page.getByLabel('Peso total (kg)',{exact:true}).fill('2');await page.getByText('Total 12,30 €',{exact:true}).waitFor()
 await page.getByRole('button',{name:'Mercadoria',exact:true}).click()
 await page.getByLabel('weight 1',{exact:true}).fill('1')
 await page.getByLabel('length 1',{exact:true}).fill('42')
 await page.getByRole('alert').filter({hasText:'Preencha comprimento'}).waitFor()
 await page.getByLabel('width 1',{exact:true}).fill('30')
 await page.getByLabel('height 1',{exact:true}).fill('6')
 await page.getByText('Peso faturável: 1,26 kg',{exact:true}).waitFor()
 await page.getByLabel('quantity 1',{exact:true}).fill('2')
 await page.getByText('Peso faturável: 2,52 kg',{exact:true}).waitFor()
 assert.equal(await page.locator('.composer-table output').first().textContent(),'0,01512')
 await page.getByLabel('weight 1',{exact:true}).fill('2')
 await page.getByText('Peso faturável: 4 kg',{exact:true}).waitFor()
 for(const field of ['length','width','height'])await page.getByLabel(field+' 1',{exact:true}).fill('')
 await page.getByText('Peso volumétrico: 0 kg',{exact:false}).waitFor()
 await page.getByRole('button',{name:'Expedição',exact:true}).click()
 assert.equal(await page.getByLabel('Volumes',{exact:true}).inputValue(),'2')
 assert.equal(await page.getByLabel('Peso total (kg)',{exact:true}).getAttribute('readonly'),'')
 await page.screenshot({path:'work/us07-composer.png',fullPage:true})
 await delivery.getByLabel('Código postal',{exact:true}).fill('1000-001');assert.equal(await select.inputValue(),'');await oldStarted
 await delivery.getByLabel('Código postal',{exact:true}).fill('4620-675');await select.locator('option[value="pt"]').waitFor({state:'attached'});releaseOld();await select.selectOption('pt')
 await delivery.getByLabel('País (ISO)').fill('ES');assert.equal(await select.inputValue(),'');assert.equal(await page.getByText('Total 12,30 €',{exact:true}).count(),0)
 await delivery.getByLabel('Código postal',{exact:true}).fill('28001');await select.locator('option[value="es"]').waitFor({state:'attached'});assert.equal(await select.locator('option[value="pt"]').count(),0)
 await delivery.getByLabel('Código postal',{exact:true}).fill('');assert.equal(await select.isDisabled(),true);assert.equal(await select.inputValue(),'')
 assert.ok(requests.every(r=>r.postal!=='99999'&&r.country!=='FR'))
 console.log('PASS dimensional cargo 1.26 kg, quantity, real weight wins, missing dimensions fallback, live errors; final delivery only; pickup/billing cannot substitute; inactive excluded; destination changes clear service/quote; obsolete response ignored; empty destination blocks selection')
}finally{await browser.close()}
