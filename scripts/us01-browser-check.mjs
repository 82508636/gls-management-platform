import assert from 'node:assert/strict'
import {createRequire} from 'node:module'
const {chromium}=createRequire(new URL('../work/e2e-runtime/package.json',import.meta.url))('playwright')
const browser=await chromium.launch({headless:true,executablePath:'C:/Program Files/Google/Chrome/Application/chrome.exe'})
const page=await browser.newPage()
const errors=[];page.on('pageerror',error=>{errors.push(error.message);console.error(error.message)})
let mode='fail',calls=0,pickupFixture=false,shipmentFixture=false
const pickup={id:'test',code:'US01',designation:'US01 Existing pickup',address:'Test',postalCode:'1000-001',locality:'Test',country:'PT',active:true}
const shipment={id:'test',shipmentNumber:'US01 Existing shipment',customerName:'Test',recipientDesignation:'Test',parcelCount:1,actualWeightKg:1,total:1,currency:'EUR',shipmentStatus:'CREATED'}
await page.route('**/api/**',route=>{
  calls++
  if(mode==='fail')return route.fulfill({status:503,body:'{}',contentType:'application/json'})
  if(mode==='denied')return route.fulfill({status:403,body:'{}',contentType:'application/json'})
  const url=new URL(route.request().url())
  const paginated=['pickup-points','recipients','customers','shipments','collaborators'].some(path=>url.pathname.endsWith('/'+path))
  const content=pickupFixture&&url.pathname.endsWith('/pickup-points')?[pickup]:shipmentFixture&&url.pathname.endsWith('/shipments')?[shipment]:[]
  return route.fulfill({contentType:'application/json',body:JSON.stringify(paginated?{content,page:Number(url.searchParams.get('page')??0),totalPages:2,totalElements:2,first:!url.searchParams.get('page')||url.searchParams.get('page')==='0',last:false}:[])})
})
await page.route('http://127.0.0.1:5173/us01-test',route=>route.fulfill({contentType:'text/html',body:`<div id="root"></div><script type="module">
import RefreshRuntime from '/@react-refresh';RefreshRuntime.injectIntoGlobalHook(window);window.$RefreshReg$=()=>{};window.$RefreshSig$=()=>type=>type;window.__vite_plugin_react_preamble_installed__=true;
const {default:React}=await import('/node_modules/.vite/deps/react.js');const {default:DOM}=await import('/node_modules/.vite/deps/react-dom_client.js');const {createRoot}=DOM;
const recovery=await import('/src/readRecovery.ts');const {ReadRecoveryNotice}=await import('/src/ReadRecoveryNotice.tsx');
const components={...await import('/src/EntitiesPages.tsx'),...await import('/src/PricingPages.tsx'),...await import('/src/SuppliersPage.tsx'),...await import('/src/OperationalServicesPages.tsx'),...await import('/src/AdditionalFeesPage.tsx'),...await import('/src/ShipmentsPage.tsx'),...await import('/src/AdminUsersPage.tsx')};
const auth={authenticated:true,roles:['ADMIN'],fetch:(input,init={})=>recovery.recoverRead(signal=>fetch(input,{...init,signal}),init.signal,{fastDelays:[20,40],slowDelay:100,timeout:1000})};
const root=createRoot(document.getElementById('root'));
window.mount=name=>root.render(React.createElement(React.StrictMode,null,React.createElement(ReadRecoveryNotice),name?React.createElement(components[name],{key:name,auth,profiles:[],categories:[],onCreate:()=>{}}):null));
window.pending=recovery.recoveryCount;window.ready=true;
</script>`}))
try {
  await page.goto('http://127.0.0.1:5173/us01-test');await page.waitForFunction(()=>window.ready)
  for(const name of ['PickupPointsPage','RecipientsPage','PricingPlansPage','SuppliersPage','OperationalServicesPage','ServiceGroupsPage','BillingZonesPage','AdditionalFeesPage','ShipmentsPage','CollaboratorsPage','AdminUsersPage']) {
    mode='fail'
    await page.evaluate(name=>window.mount(name),name)
    await page.getByRole('status').filter({hasText:'A recuperar automaticamente'}).waitFor()
    assert.equal(await page.getByRole('button',{name:/tentar novamente|repetir/i}).count(),0,name)
    assert.equal(await page.getByText(/Ainda não existem/).count(),0,name+' must not show false empty state')
    mode='ok';await page.waitForFunction(()=>window.pending()===0)
    await page.waitForTimeout(50)
    assert.equal(await page.locator('main [role="alert"]').count(),0,name+' must clear errors after recovery')
    await page.evaluate(()=>window.mount(null));await page.waitForTimeout(30)
    console.log('PASS initial failure/recovery/unmount:',name)
  }
  pickupFixture=true
  await page.evaluate(()=>window.mount('PickupPointsPage'));await page.getByText(pickup.designation,{exact:true}).waitFor()
  mode='fail';await page.getByRole('button',{name:'Seguinte',exact:true}).click()
  await page.getByRole('status').filter({hasText:'A recuperar automaticamente'}).waitFor()
  assert.equal(await page.getByText(pickup.designation,{exact:true}).isVisible(),true)
  await page.evaluate(()=>window.mount(null));await page.waitForFunction(()=>window.pending()===0)
  const stopped=calls;await page.waitForTimeout(250);assert.equal(calls,stopped,'unmount cancels background retry')

  mode='ok';shipmentFixture=true
  await page.evaluate(()=>window.mount('ShipmentsPage'));await page.getByText(shipment.shipmentNumber,{exact:true}).waitFor()
  mode='fail';await page.getByRole('button',{name:'Atualizar',exact:true}).click()
  await page.getByRole('status').filter({hasText:'A recuperar automaticamente'}).waitFor()
  assert.equal(await page.getByText(shipment.shipmentNumber,{exact:true}).isVisible(),true)
  mode='ok';await page.waitForFunction(()=>window.pending()===0)
  await page.evaluate(()=>window.mount(null));await page.waitForTimeout(30)

  mode='denied';const before=calls
  await page.evaluate(()=>window.mount('RecipientsPage'));await page.getByRole('alert').waitFor()
  await page.waitForTimeout(250)
  assert.ok(calls-before<=2,'403 must not retry (StrictMode may start 2 initial effects)')
  assert.equal(await page.getByText('Ainda não existem destinatários.').count(),0)
  assert.deepEqual(errors,[])
  console.log('PASS stale rows, automatic recovery, cancellation, terminal permissions and no false empty states; no real data written')
} finally {await browser.close()}
