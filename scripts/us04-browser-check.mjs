import assert from 'node:assert/strict'
import {createRequire} from 'node:module'
const {chromium}=createRequire(new URL('../work/e2e-runtime/package.json',import.meta.url))('playwright')
const browser=await chromium.launch({headless:true,executablePath:'C:/Program Files/Google/Chrome/Application/chrome.exe'})
try{
 const page=await browser.newPage();page.setDefaultTimeout(60000)
 let assignment={planId:null,revision:0,code:null,designation:null,version:null},quoted=false
 const plan={id:'plan',code:'US04',designation:'Cliente Teste',version:1,status:'ACTIVE'}
 await page.route('**/api/**',async route=>{
  const request=route.request(),url=new URL(request.url());let result=[]
  if(url.pathname.endsWith('/customers'))result={content:[{id:'client',customerCode:'123456',shippingName:'US04 Cliente',active:true}],totalElements:1}
  else if(url.pathname.endsWith('/plans'))result=[plan]
  else if(url.pathname.endsWith('/plan')){
   if(request.method()==='PUT'){const body=request.postDataJSON();assert.equal(body.revision,assignment.revision);assignment={planId:body.planId,revision:assignment.revision+1,code:'US04',designation:'Cliente Teste',version:1}}
   result=assignment
  }else if(url.pathname.endsWith('/services')){
   assert.equal(url.searchParams.get('postalCode'),'1000-001');assert.ok(url.searchParams.get('shipmentDate'))
   if(!assignment.planId)return route.fulfill({status:409,contentType:'application/json',body:JSON.stringify({message:'O cliente não tem tabela de preços associada.'})})
   result={table:assignment,services:[{id:'s1',code:'ONE',designation:'Serviço da tabela',active:true}]}
  }else if(url.pathname.endsWith('/quote')){
   const body=Object.fromEntries(url.searchParams);assert.equal(request.method(),'GET');assert.equal(body.planId,'plan');assert.ok(url.pathname.includes('/customers/client/'));assert.equal(body.routeCode,'ONE');quoted=true
   result={planId:'plan',planCode:'US04',planVersion:1,subtotal:10,total:12.3,vat:2.3,basePrice:10,fuelSurcharge:0,currency:'EUR'}
  }
  return route.fulfill({contentType:'application/json',body:JSON.stringify(result)})
 })
 await page.route('http://127.0.0.1:5173/us04-test',route=>route.fulfill({contentType:'text/html',body:`<div id="root"></div><script type="module">
 import RefreshRuntime from '/@react-refresh';RefreshRuntime.injectIntoGlobalHook(window);window.$RefreshReg$=()=>{};window.$RefreshSig$=()=>type=>type;window.__vite_plugin_react_preamble_installed__=true;
 const {default:React}=await import('/node_modules/.vite/deps/react.js');const {default:DOM}=await import('/node_modules/.vite/deps/react-dom_client.js');
 const {CustomerPricing}=await import('/src/CustomerPricing.tsx');const {ShipmentCreate}=await import('/src/ShipmentComposer.tsx');
 const auth={authenticated:true,roles:['ADMIN'],fetch:(input,init)=>fetch(input,init)};const root=DOM.createRoot(document.getElementById('root'));
 window.profile=()=>root.render(React.createElement(CustomerPricing,{auth,customerId:'client'}));
 window.composer=()=>root.render(React.createElement(ShipmentCreate,{auth,onClose:()=>{},onSaved:()=>{}}));window.profile();
 </script>`}))
 await page.goto('http://127.0.0.1:5173/us04-test')
 await page.getByText('Sem tabela associada. Não é possível calcular envios.').waitFor()
 await page.getByLabel('Tabela associada').selectOption('plan')
 await page.getByRole('button',{name:'Guardar tabela do cliente'}).click()
 await page.getByText('Tabela do cliente guardada.').waitFor()
 console.log('PASS profile explicitly associates one table')
 async function selectCustomerAndDestination(){
  await page.getByPlaceholder('Código, nome ou NIF').fill('US04')
  await page.getByRole('option',{name:/US04 Cliente/}).click()
  await page.getByRole('region',{name:'Local de entrega'}).getByLabel('Código postal',{exact:true}).fill('1000-001')
 }
 await page.evaluate(()=>window.composer());await selectCustomerAndDestination()
 await page.getByText('Tabela aplicada: US04 — Cliente Teste · v1').waitFor()
 assert.equal(await page.getByLabel('Serviço',{exact:true}).locator('option').count(),2)
 await page.getByLabel('Serviço',{exact:true}).selectOption('s1')
 await page.getByLabel('Peso total (kg)',{exact:true}).fill('2')
 await page.getByText('Total 12,30 €',{exact:true}).waitFor();assert.equal(quoted,true)
 console.log('PASS service filtering, table identification and quote use the assigned table')
 assignment={...assignment,planId:null};await page.evaluate(()=>window.profile());await page.getByLabel('Tabela associada').waitFor()
 await page.evaluate(()=>window.composer());await selectCustomerAndDestination()
 await page.getByRole('alert').filter({hasText:'não tem tabela'}).waitFor()
 assert.equal(await page.getByLabel('Serviço',{exact:true}).isDisabled(),true)
 console.log('PASS missing assignment blocks service selection with a clear message')
}finally{await browser.close()}
