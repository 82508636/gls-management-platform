import assert from 'node:assert/strict'
import {createRequire} from 'node:module'
const {chromium}=createRequire(new URL('../work/e2e-runtime/package.json',import.meta.url))('playwright')
const browser=await chromium.launch({headless:true,executablePath:'C:/Program Files/Google/Chrome/Application/chrome.exe'})
try{
 const page=await browser.newPage();page.setDefaultTimeout(60000);const requests=[];let releaseOld,oldStartedResolve
 const oldStarted=new Promise(resolve=>oldStartedResolve=resolve),oldGate=new Promise(resolve=>releaseOld=resolve)
 await page.route('**/api/**',async route=>{
  const url=new URL(route.request().url());let value=[]
  if(url.pathname.endsWith('/customers'))value={content:[{id:'client',customerCode:'1',shippingName:'US06 Cliente',active:true,country:'ES',postalCode:'28001',address:'Recolha Espanha',billingCountry:'FR',billingPostalCode:'75001'}],totalElements:1}
  else if(url.pathname.endsWith('/services')){
   const country=url.searchParams.get('country'),postal=url.searchParams.get('postalCode');requests.push({country,postal})
   if(postal==='1000-001'){oldStartedResolve();await oldGate}
   const id=country==='PT'&&postal==='4620-675'?'pt':country==='ES'&&postal==='28001'?'es':null
   value={table:{planId:'plan',code:'BASE',designation:'Geral',version:1,revision:1},services:id?[{id,code:id,designation:id,active:true},{id:'inactive',code:'off',designation:'Inativo',active:false}]:[]}
  }else if(url.pathname.endsWith('/quote'))value={basePrice:10,fuelSurcharge:0,subtotal:10,vat:2.3,total:12.3,currency:'EUR'}
  await route.fulfill({contentType:'application/json',body:JSON.stringify(value)}).catch(()=>{})
 })
 await page.route('http://localhost:5173/us06-test',route=>route.fulfill({contentType:'text/html',body:`<div id="root"></div><script type="module">
 import RefreshRuntime from '/@react-refresh';RefreshRuntime.injectIntoGlobalHook(window);window.$RefreshReg$=()=>{};window.$RefreshSig$=()=>type=>type;window.__vite_plugin_react_preamble_installed__=true;
 const {default:React}=await import('/node_modules/.vite/deps/react.js');const {default:DOM}=await import('/node_modules/.vite/deps/react-dom_client.js');const {ShipmentCreate}=await import('/src/ShipmentComposer.tsx');
 const auth={authenticated:true,roles:['ADMIN'],fetch:(input,init)=>fetch(input,init)};DOM.createRoot(document.getElementById('root')).render(React.createElement(ShipmentCreate,{auth,onClose:()=>{},onSaved:()=>{}}));</script>`}))
 await page.goto('http://localhost:5173/us06-test');await page.getByPlaceholder('Código, nome ou NIF').fill('US06');await page.getByRole('option',{name:/US06 Cliente/}).click()
 const delivery=page.getByRole('region',{name:'Local de entrega'}),pickup=page.getByRole('region',{name:'Local de recolha'}),select=page.getByLabel('Serviço',{exact:true})
 assert.equal(await select.isDisabled(),true);assert.equal(requests.length,0)
 await delivery.getByLabel('Código postal',{exact:true}).fill('4620-675');await select.locator('option[value="pt"]').waitFor({state:'attached'});assert.equal(await select.locator('option[value="inactive"]').count(),0)
 await select.selectOption('pt');await pickup.getByLabel('Código postal',{exact:true}).fill('99999');await pickup.getByLabel('País (ISO)').fill('FR');assert.equal(await select.inputValue(),'pt')
 await page.getByLabel('Peso total (kg)',{exact:true}).fill('2');await page.getByText('Total 12,30 €',{exact:true}).waitFor()
 await delivery.getByLabel('Código postal',{exact:true}).fill('1000-001');assert.equal(await select.inputValue(),'');await oldStarted
 await delivery.getByLabel('Código postal',{exact:true}).fill('4620-675');await select.locator('option[value="pt"]').waitFor({state:'attached'});releaseOld();await select.selectOption('pt')
 await delivery.getByLabel('País (ISO)').fill('ES');assert.equal(await select.inputValue(),'');assert.equal(await page.getByText('Total 12,30 €',{exact:true}).count(),0)
 await delivery.getByLabel('Código postal',{exact:true}).fill('28001');await select.locator('option[value="es"]').waitFor({state:'attached'});assert.equal(await select.locator('option[value="pt"]').count(),0)
 await delivery.getByLabel('Código postal',{exact:true}).fill('');assert.equal(await select.isDisabled(),true);assert.equal(await select.inputValue(),'')
 assert.ok(requests.every(r=>r.postal!=='99999'&&r.country!=='FR'))
 console.log('PASS final delivery only; pickup/billing cannot substitute; inactive excluded; destination changes clear service/quote; obsolete response ignored; empty destination blocks selection')
}finally{await browser.close()}
