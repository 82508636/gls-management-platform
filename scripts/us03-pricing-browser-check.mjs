// Actual React components, isolated API fixtures: no application data written.
import assert from 'node:assert/strict'
import {createRequire} from 'node:module'
const {chromium}=createRequire(new URL('../work/e2e-runtime/package.json',import.meta.url))('playwright')
const browser=await chromium.launch({headless:true,executablePath:'C:/Program Files/Google/Chrome/Application/chrome.exe'})
try {
 const page=await browser.newPage();let body,status='ACTIVE'
 page.setDefaultTimeout(60000)
 page.on('pageerror',error=>console.error(error.message))
 await page.route('**/api/**',route=>{
  const path=new URL(route.request().url()).pathname
  let data=[]
  if(path.endsWith('/plans'))data=[{id:'plan',code:'US03',designation:'US03 Test',version:1,status,currency:'EUR',validFrom:'2026-01-01',validTo:null}]
  else if(path.endsWith('/operational-services'))data=[{id:'service',code:'PT',designation:'Courier',groupId:'group',groupDesignation:'Nacional',active:true}]
  else if(route.request().method()==='PUT'){body=route.request().postDataJSON();data={groupId:'group',revision:1,grid:body}}
  return route.fulfill({contentType:'application/json',body:JSON.stringify(data)})
 })
 await page.route('http://127.0.0.1:5173/us03-test',route=>route.fulfill({contentType:'text/html',body:`<div id="root"></div><script type="module">
 import RefreshRuntime from '/@react-refresh';RefreshRuntime.injectIntoGlobalHook(window);window.$RefreshReg$=()=>{};window.$RefreshSig$=()=>type=>type;window.__vite_plugin_react_preamble_installed__=true;
 const {default:React}=await import('/node_modules/.vite/deps/react.js');const {default:DOM}=await import('/node_modules/.vite/deps/react-dom_client.js');
 const {PricingPlansPage}=await import('/src/PricingPages.tsx');
 DOM.createRoot(document.getElementById('root')).render(React.createElement(PricingPlansPage,{auth:{authenticated:true,roles:['ADMIN'],fetch:(input,init)=>fetch(input,init)}}));
 </script>`}))
 for(status of ['ACTIVE','DRAFT']){
  await page.goto('http://127.0.0.1:5173/us03-test')
  await page.getByRole('button',{name:/Nacional/}).click()
  assert.equal(await page.getByRole('button',{name:/Ativar tabela/i}).count(),0)
  await page.getByLabel('Peso máximo 1',{exact:true}).fill('5')
  await page.getByRole('button',{name:'Gravar tabela',exact:true}).click()
  await page.getByText('Preços guardados.',{exact:true}).waitFor()
  assert.equal(body.rows[0].prices.service,null)
  await page.getByLabel('Courier preço 1',{exact:true}).fill('0')
  await page.getByRole('button',{name:'Gravar tabela',exact:true}).click()
  await page.getByText('Preços guardados.',{exact:true}).waitFor()
  assert.equal(body.rows[0].prices.service,0)
  console.log('PASS editable saved '+status+' plan; blank remains null; explicit zero retained; no activation button')
 }
 status='ARCHIVED';await page.goto('http://127.0.0.1:5173/us03-test')
 await page.getByRole('button',{name:/Nacional/}).click()
 assert.equal(await page.getByLabel('Peso máximo 1',{exact:true}).isDisabled(),true)
 console.log('PASS archived grid is read-only')
} finally {await browser.close()}
