import assert from 'node:assert/strict'
import {createRequire} from 'node:module'
const {chromium}=createRequire(new URL('../work/e2e-runtime/package.json',import.meta.url))('playwright')
const browser=await chromium.launch({headless:true,executablePath:'C:/Program Files/Google/Chrome/Application/chrome.exe'})
try{
 const page=await browser.newPage();page.setDefaultTimeout(60000)
 let writes=0,assignment={planId:'base',revision:1,code:'BASE',designation:'Geral',version:1}
 const original={revision:1,rows:[{weight:10,prices:{s1:10,s2:20}},{weight:20,prices:{s1:15,s2:null}}],extraPrices:{s1:0.5,s2:1},extraStepKg:1}
 await page.route('**/api/**',async route=>{
  const req=route.request(),path=new URL(req.url()).pathname;let value=[]
  if(path.endsWith('/plans'))value=[{id:'base',code:'BASE',designation:'Geral',version:1,status:'ACTIVE'},{id:'private-other',ownerCustomerId:'other',code:'PRIVATE',designation:'Outro',version:1,status:'ACTIVE'}]
  else if(path.endsWith('/plan'))value=assignment
  else if(path.endsWith('/operational-services'))value=['s1','s2'].map(id=>({id,code:id,designation:id,groupId:'g',groupDesignation:'Nacional',active:true}))
  else if(path.endsWith('/service-prices'))value=[{groupId:'g',revision:1,grid:original}]
  else if(path.endsWith('/custom-prices/g')){
   const body=req.postDataJSON();assert.equal(req.method(),'PUT');assert.equal(body.planId,writes?'private':'base');assert.equal(body.assignmentRevision,writes?2:1)
   assert.equal(body.grid.rows[0].prices.s2,20);assert.equal(body.grid.rows[1].prices.s1,15);assert.equal(body.grid.rows[1].prices.s2,null);assert.equal(body.grid.extraPrices.s1,0.5)
   assert.equal(body.grid.rows[0].prices.s1,writes?7:8);writes++
   assignment={...assignment,planId:'private',revision:2,code:'CLI-TEST',designation:'Personalizada'}
   value={assignment,saved:{groupId:'g',revision:1+writes,grid:{...body.grid,revision:1+writes}}}
  }else if(path.endsWith('/price-history'))value=[{group_id:'g',actor:'admin-test',changed_at:'2026-10-13T10:00:00Z'}]
  else if(req.method()!=='GET')throw new Error('Unexpected write: '+path)
  await route.fulfill({contentType:'application/json',body:JSON.stringify(value)})
 })
 await page.route('http://localhost:5173/us05-test',route=>route.fulfill({contentType:'text/html',body:`<div id="root"></div><script type="module">
 import RefreshRuntime from '/@react-refresh';RefreshRuntime.injectIntoGlobalHook(window);window.$RefreshReg$=()=>{};window.$RefreshSig$=()=>type=>type;window.__vite_plugin_react_preamble_installed__=true;
 const {default:React}=await import('/node_modules/.vite/deps/react.js');const {default:DOM}=await import('/node_modules/.vite/deps/react-dom_client.js');const {CustomerPricing}=await import('/src/CustomerPricing.tsx');
 const auth={authenticated:true,roles:['ADMIN'],fetch:(input,init)=>fetch(input,init)};DOM.createRoot(document.getElementById('root')).render(React.createElement(CustomerPricing,{auth,customerId:'client'}));</script>`}))
 await page.goto('http://localhost:5173/us05-test')
 await page.getByRole('button',{name:'Personalizar preços deste cliente'}).click();assert.equal(writes,0)
 assert.equal(await page.getByLabel('Tabela associada').locator('option[value="private-other"]').count(),0)
 await page.getByRole('button',{name:/Nacional/}).click()
 assert.equal(await page.getByLabel('s1 preço 1',{exact:true}).inputValue(),'10')
 await page.getByLabel('s1 preço 1',{exact:true}).fill('8');await page.getByRole('button',{name:'Gravar tabela',exact:true}).click()
 await page.getByText('Preços personalizados guardados.').waitFor();assert.equal(writes,1)
 await page.getByLabel('s1 preço 1',{exact:true}).fill('7');await page.getByRole('button',{name:'Gravar tabela',exact:true}).click()
 await page.getByText('Preços personalizados guardados.').waitFor();assert.equal(writes,2)
 await page.getByRole('button',{name:'Consultar histórico de preços'}).click();await page.getByText(/Utilizador admin-test/).waitFor()
 assert.equal(original.rows[0].prices.s1,10)
 console.log('PASS editor starts from original; no write on open; custom save preserves untouched cells/null/extras; subsequent save targets private plan; other customer plans hidden; audit shown')
}finally{await browser.close()}
