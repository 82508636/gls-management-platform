import assert from 'node:assert/strict'
import {createRequire} from 'node:module'
const {chromium}=createRequire(new URL('../work/e2e-runtime/package.json',import.meta.url))('playwright')
const browser=await chromium.launch({headless:true,executablePath:'C:/Program Files/Google/Chrome/Application/chrome.exe'})
try {
 const page=await browser.newPage();page.setDefaultTimeout(30000);const quotes=[],saved=[];let fail=false,pending=false
 await page.route('**/api/**',async route=>{
  const path=new URL(route.request().url()).pathname;let value=[]
  if(path.endsWith('/shipments/complete')){saved.push(route.request().postDataJSON());await new Promise(r=>setTimeout(r,150));await route.fulfill({status:pending?202:201,contentType:'application/json',body:JSON.stringify(pending?{message:'Pendente'}:{id:'saved',shipmentNumber:'TEST-1'})});return}
  else if(path.endsWith('/customers'))value={content:[{id:'client',customerCode:'1',shippingName:'US08 Cliente',active:true,country:'PT'}],totalElements:1}
  else if(path.endsWith('/services'))value={table:{planId:'plan',code:'BASE',designation:'Geral',version:1,revision:1},services:[{id:'service',code:'S',designation:'Serviço',active:true}]}
  else if(path.endsWith('/carriers'))value=[{id:'carrier',designation:'Transportador US08'}]
  else if(path.endsWith('/quote')){
   const body=route.request().postDataJSON();quotes.push(body)
   if(fail){await route.fulfill({status:400,contentType:'application/json',body:JSON.stringify({message:'O escalão aplicável não tem preço configurado.'})});return}
   value={planId:'plan',planCode:'BASE',planVersion:1,basePrice:2.06,fuelSurcharge:0.14,subtotal:2.06,vat:0.51,total:2.71,currency:'EUR',actualWeightKg:body.actualWeightKg,volumetricWeightKg:0,chargeableWeightKg:body.actualWeightKg,breakdown:{bracketLimitKg:10,bracketPrice:2.06,additionalBlocks:0,additionalUnitPrice:null,additionalWeightPrice:0,feeId:'fee',feeCode:'FUEL',feeName:'Combustível',feeVersion:1,feeAmount:0.14,transportVatPercent:23,feeVatPercent:23,transportVat:0.47,feeVat:0.04}}
  }
  await route.fulfill({contentType:'application/json',body:JSON.stringify(value)})
 })
 await page.route('http://localhost:5173/us08-test',route=>route.fulfill({contentType:'text/html',body:`<div id="root"></div><script type="module">
 import RefreshRuntime from '/@react-refresh';RefreshRuntime.injectIntoGlobalHook(window);window.$RefreshReg$=()=>{};window.$RefreshSig$=()=>type=>type;window.__vite_plugin_react_preamble_installed__=true;
 const {default:React}=await import('/node_modules/.vite/deps/react.js');const {default:DOM}=await import('/node_modules/.vite/deps/react-dom_client.js');const {ShipmentCreate}=await import('/src/ShipmentComposer.tsx');
 const auth={authenticated:true,roles:['ADMIN'],fetch:(input,init)=>fetch(input,init)};window.savedCount=0;DOM.createRoot(document.getElementById('root')).render(React.createElement(ShipmentCreate,{auth,onClose:()=>{},onSaved:()=>{window.savedCount++}}));</script>`}))
 await page.goto('http://localhost:5173/us08-test')
 await page.getByPlaceholder('Código, nome ou NIF').fill('US08');await page.getByRole('option',{name:/US08 Cliente/}).click()
 await page.getByRole('region',{name:'Local de entrega'}).getByLabel('Código postal',{exact:true}).fill('4620-675')
 await page.getByLabel('Serviço',{exact:true}).selectOption('service');await page.getByLabel('Peso total (kg)',{exact:true}).fill('6')
 await page.getByText('Total 2,71 €',{exact:true}).waitFor();await page.getByText('Subtotal 2,06 €',{exact:true}).waitFor()
 await page.getByLabel('Fornecedor',{exact:true}).first().selectOption('carrier')
 await page.getByLabel('Cobrança (€)',{exact:true}).fill('50');await page.getByLabel('Retorno encomenda',{exact:true}).check()
 await page.getByRole('button',{name:'Preços e Taxas',exact:true}).click()
 const section=page.getByRole('region',{name:'Preços e Taxas',exact:true})
 await section.getByLabel('Quantidade para taxa adicional',{exact:true}).fill('2')
 await page.waitForFunction(()=>document.querySelector('[aria-label="Detalhe do cálculo"]')?.textContent?.includes('2,71'))
 await page.waitForTimeout(500)
 const body=quotes.at(-1);assert.equal(body.actualWeightKg,'6');assert.deepEqual(body.feeInputs,{codAmount:'50',enteredQuantity:'2',returnShipment:true,supplierId:'carrier'})
 assert.match(await section.getByLabel('Taxa combustível',{exact:true}).first().inputValue(),/0,14/)
 assert.match(await section.getByLabel('Subtotal venda',{exact:true}).inputValue(),/2,06/)
 assert.match(await section.getByLabel('Total venda',{exact:true}).inputValue(),/2,71/)
 assert.match(await section.getByLabel('Total custos',{exact:true}).inputValue(),/0,00/)
 assert.match(await section.getByLabel('Ganho',{exact:true}).inputValue(),/2,06/)
 fail=true;await section.getByLabel('Quantidade para taxa adicional',{exact:true}).fill('3')
 await page.getByRole('alert').filter({hasText:'não tem preço configurado'}).waitFor()
 assert.equal(await section.getByLabel('Total venda',{exact:true}).inputValue(),'')
 assert.equal(await section.getByLabel('Ganho',{exact:true}).inputValue(),'')
 assert.equal(await page.getByRole('button',{name:'Gravar',exact:true}).isDisabled(),true)
 fail=false;await section.getByLabel('Quantidade para taxa adicional',{exact:true}).fill('2')
 await page.getByRole('button',{name:'Expedição',exact:true}).click()
 const delivery=page.getByRole('region',{name:'Local de entrega'})
 await delivery.getByLabel('Entidade',{exact:true}).fill('Destino US08')
 await delivery.getByLabel('Morada',{exact:true}).fill('Rua de teste')
 await delivery.getByLabel('Localidade',{exact:true}).fill('Lousada')
 await page.getByLabel('Observações de entrega',{exact:true}).fill('Entregar na receção')
 await page.getByRole('button',{name:'Gravar',exact:true}).click()
 await page.getByRole('alert').filter({hasText:'país de recolha'}).waitFor()
 assert.equal(saved.length,0)
 await page.getByLabel('Sem recolha (entrega em armazém)',{exact:true}).check()
 await page.getByText('Total 2,71 €',{exact:true}).waitFor()
 await page.locator('form').evaluate(form=>{form.requestSubmit();form.requestSubmit()})
 await page.waitForTimeout(300)
 assert.equal(saved.length,1)
 assert.equal(saved[0].expectedPrice.subtotal,2.06);assert.equal(saved[0].expectedPrice.total,2.71)
 assert.equal(saved[0].recipient.designation,'Destino US08')
 assert.equal(saved[0].formDetails.deliveryNotes,'Entregar na receção')
 assert.equal(saved[0].formDetails.version,2)
 assert.equal(await page.evaluate(()=>window.savedCount),1)
 pending=true;await page.getByRole('button',{name:'Gravar',exact:true}).click()
 await page.getByRole('alert').filter({hasText:'gravação ainda não foi confirmada'}).waitFor()
 assert.equal(await page.evaluate(()=>window.savedCount),1)
 assert.equal(await page.getByRole('button',{name:'Gravar',exact:true}).isDisabled(),true)
 console.log('PASS US08: subtotal before fees, fuel/VAT/total visible, relevant inputs trigger quote, missing prices clear totals (real component, mocked API).')
} finally {await browser.close()}
