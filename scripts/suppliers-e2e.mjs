import {assertTestIsolation} from './assert-test-isolation.mjs'
assertTestIsolation()
// Local development smoke test. Cleans only its own random supplier/category/user.
import { execFileSync } from 'node:child_process'
import { createRequire } from 'node:module'
import { randomBytes } from 'node:crypto'
import { fileURLToPath } from 'node:url'
import assert from 'node:assert/strict'

const root=fileURLToPath(new URL('../',import.meta.url))
const compose=['compose','-f','compose.yaml','-f','compose.test.yaml']
const config=JSON.parse(execFileSync('docker',[...compose,'config','--format','json'],{cwd:root,encoding:'utf8',stdio:['ignore','pipe','pipe']}))
assert.equal(config.name,'gls-management-platform-test','Executar apenas no ambiente de testes isolado')
const {chromium}=createRequire(new URL('../work/e2e-runtime/package.json',import.meta.url))('playwright')
const suffix=randomBytes(8).toString('hex'), username=`e2e-suppliers-${suffix}`, code=`E2E_${suffix.toUpperCase()}`
const password=`Test-${randomBytes(20).toString('base64url')}!aA1`
const kc='http://localhost:8180', app='http://localhost:5173', gateway='http://localhost:8090'
let userId, browser, page
async function adminToken() {
  const env=config.services.keycloak.environment
  const r=await fetch(`${kc}/realms/master/protocol/openid-connect/token`,{method:'POST',headers:{'Content-Type':'application/x-www-form-urlencoded'},body:new URLSearchParams({client_id:'admin-cli',grant_type:'password',username:process.env.KEYCLOAK_ADMIN??env.KC_BOOTSTRAP_ADMIN_USERNAME,password:process.env.KEYCLOAK_ADMIN_PASSWORD??env.KC_BOOTSTRAP_ADMIN_PASSWORD}),signal:AbortSignal.timeout(20000)})
  assert.equal(r.status,200,'Admin authentication'); return (await r.json()).access_token
}
async function admin(path,token,init={}) {
  const r=await fetch(`${kc}/admin/realms/ltft${path}`,{...init,headers:{Authorization:`Bearer ${token}`,'Content-Type':'application/json'},signal:AbortSignal.timeout(20000)})
  assert(r.ok,`Keycloak ${init.method??'GET'} HTTP ${r.status}`); return r
}
try {
  const token=await adminToken()
  const user=await admin('/users',token,{method:'POST',body:JSON.stringify({username,enabled:true,emailVerified:true,email:`${username}@example.test`,firstName:'E2E',lastName:'Suppliers',credentials:[{type:'password',value:password,temporary:false}]})})
  userId=user.headers.get('location').split('/').pop()
  const role=await (await admin('/roles/ADMIN',token)).json()
  await admin(`/users/${userId}/role-mappings/realm`,token,{method:'POST',body:JSON.stringify([role])})
  browser=await chromium.launch({headless:true,executablePath:process.env.PLAYWRIGHT_EXECUTABLE_PATH??'C:/Program Files/Google/Chrome/Application/chrome.exe'})
  page=await browser.newPage({viewport:{width:1440,height:960}})
  page.on('pageerror',error=>console.error('Browser error:',error.message))
  let accessToken
  page.on('request',r=>{if(r.url().startsWith(`${gateway}/api/suppliers`)) accessToken=r.headers().authorization})

  await page.goto(`${app}/entidades/fornecedores`)
  await page.getByRole('button',{name:'Login',exact:true}).click()
  await page.getByLabel(/Username|Utilizador|Email/i).fill(username)
  await page.locator('input[name="password"]').fill(password)
  await page.getByRole('button',{name:/Sign In|Entrar|Iniciar sessão/i}).click()
  await page.waitForURL(url=>url.origin===app,{timeout:30000})
  await page.locator('header details.user-menu').waitFor({timeout:30000})
  await page.goto(`${app}/entidades/fornecedores`)
  await page.getByRole('button',{name:'Gerir categorias',exact:true}).click()
  const dialog=page.getByRole('dialog')
  await dialog.getByRole('cell',{name:'Água',exact:true}).waitFor()
  for(const designation of ['Telemóvel/Internet','Subcontratos de transportes','Seguradoras','Restaurantes','Rendas','Publicidade','Postos Combustível','Outros','Oficinas e Mecânicos','Multas','Material de Escritório','Lojas Peças Auto','Limpeza/Prod. Limpeza','Informática e Consumíveis','Impostos','Contabilidade/Honorários','Consumíveis','Centro Inspeções','Autoestradas e Portagens','Água']) {
    assert.equal(await dialog.getByRole('cell',{name:designation,exact:true}).count(),1,`Seed category ${designation}`)
  }
  await page.screenshot({path:`${root}/work/runtime/supplier-categories.png`})
  await dialog.getByLabel('Designação *',{exact:true}).fill(code)
  await dialog.getByLabel('Cor',{exact:true}).fill('#19bca5')
  const categoryResponse=page.waitForResponse(r=>r.url().endsWith('/suppliers/categories') && r.request().method()==='POST')
  await dialog.getByRole('button',{name:'Adicionar categoria',exact:true}).click()
  const categoryResult=await categoryResponse
  assert.equal(categoryResult.status(),201,'Create category')
  const category=await categoryResult.json()
  assert.equal(category.color,'#19bca5','Category color persisted')
  await dialog.getByRole('button',{name:`Editar ${code}`,exact:true}).click()
  assert.equal(await dialog.getByLabel('Cor',{exact:true}).inputValue(),'#19bca5')
  await dialog.getByLabel('Cor',{exact:true}).fill('#a45bbf')
  const categoryEdit=page.waitForResponse(r=>r.url().endsWith(`/suppliers/categories/${category.id}`) && r.request().method()==='PUT')
  await dialog.getByRole('button',{name:'Guardar categoria',exact:true}).click()
  assert.equal((await categoryEdit).status(),200,'Category edit')
  page.once('dialog',confirmation=>confirmation.accept())
  const categoryDisable=page.waitForResponse(r=>r.url().endsWith(`/suppliers/categories/${category.id}`) && r.request().method()==='PUT')
  await dialog.getByRole('button',{name:`Desativar ${code}`,exact:true}).click()
  assert.equal((await (await categoryDisable).json()).active,false,'Category deactivated')
  page.once('dialog',confirmation=>confirmation.accept())
  const categoryEnable=page.waitForResponse(r=>r.url().endsWith(`/suppliers/categories/${category.id}`) && r.request().method()==='PUT')
  await dialog.getByRole('button',{name:`Reativar ${code}`,exact:true}).click()
  assert.equal((await (await categoryEnable).json()).active,true,'Category reactivated')
  await dialog.getByRole('button',{name:'Fechar',exact:true}).click()
  await page.getByRole('button',{name:'+ Novo fornecedor',exact:true}).click()
  await page.getByLabel('Designação curta *',{exact:true}).fill(code)
  await page.locator('select').filter({has:page.locator(`option[value="${category.id}"]`)}).selectOption(category.id)
  await page.getByLabel('Empresa *',{exact:true}).fill('Empresa teste E2E')
  await page.getByLabel('Designação social',{exact:true}).fill('Fornecedor teste E2E')
  await page.getByLabel('É transportador',{exact:true}).check()
  await page.getByLabel('LTFT',{exact:true}).check()
  await page.getByLabel('Observações',{exact:true}).fill('Teste temporário de persistência')
  await page.screenshot({path:`${root}/work/runtime/suppliers-desktop.png`,fullPage:true})
  const createResponse=page.waitForResponse(r=>r.url()===`${gateway}/api/suppliers` && r.request().method()==='POST')
  await page.getByRole('button',{name:'Guardar fornecedor',exact:true}).click()
  const created=await createResponse; assert.equal(created.status(),201,'Create supplier')
  const supplier=await created.json()
  assert.equal(supplier.data.shortName,code);assert.equal(supplier.createdBy,username)
  assert.deepEqual(supplier.data.authorizedAgencies,['LTFT']);assert.equal(supplier.data.billingAgency,'LTFT');assert(supplier.code>0)
  await page.getByPlaceholder('Código, designação ou NIF').waitFor()
  await page.reload()
  await page.getByPlaceholder('Código, designação ou NIF').fill(code)
  const row=page.locator('tbody tr').filter({hasText:code})
  await row.getByRole('button',{name:'Editar',exact:true}).click()
  assert.equal(await page.getByLabel('Observações',{exact:true}).inputValue(),'Teste temporário de persistência')
  await page.getByLabel('Fornecedor ativo',{exact:true}).uncheck()
  const updateResponse=page.waitForResponse(r=>r.url().endsWith(`/suppliers/${supplier.id}`) && r.request().method()==='PUT')
  await page.getByRole('button',{name:'Guardar fornecedor',exact:true}).click()
  const updated=await updateResponse;assert.equal(updated.status(),200)
  const edited=await updated.json();assert.equal(edited.data.active,false);assert(edited.version>supplier.version)
  const call=(path,body)=>fetch(`${gateway}/api${path}`,{method:'PUT',headers:{Authorization:accessToken,'Content-Type':'application/json'},body:JSON.stringify(body),signal:AbortSignal.timeout(20000)})
  assert.equal((await call(`/suppliers/${supplier.id}`,{...supplier.data,version:supplier.version})).status,409,'Stale version')
  assert.equal((await call(`/suppliers/${supplier.id}`,{...edited.data,version:edited.version,authorizedAgencies:[]})).status,400,'Billing agency validation')
  assert.equal((await call(`/suppliers/${supplier.id}`,{...edited.data,version:edited.version,iban:'INVALID'})).status,422,'Invalid IBAN')
  await row.getByRole('button',{name:'Editar',exact:true}).click()
  await page.setViewportSize({width:390,height:844})
  await page.screenshot({path:`${root}/work/runtime/suppliers-mobile.png`,fullPage:true})
  assert(await page.evaluate(()=>document.documentElement.scrollWidth<=window.innerWidth+1),'Mobile page has no horizontal overflow')
  console.log('PASS suppliers: 20 initial categories without duplicates, color persistence/edit, deactivate/reactivate, OIDC, supplier create/reload/edit, audit, version 409, agency/IBAN 422, desktop/mobile layout')
} catch(error) {
  if(page) await page.screenshot({path:`${root}/work/runtime/suppliers-failure.png`,fullPage:true}).catch(()=>{})
  throw error
} finally {
  if(browser) await browser.close()
  try {
    if(userId) {
      const db=config.services['catalog-postgres'].environment
      assert(/^E2E_[A-F0-9]{16}$/.test(code));assert(/^e2e-suppliers-[a-f0-9]{16}$/.test(username))
      execFileSync('docker',[...compose,'exec','-T','catalog-postgres','psql','-U',db.POSTGRES_USER,'-d',db.POSTGRES_DB,'-v','ON_ERROR_STOP=1','-c',`BEGIN; DELETE FROM suppliers WHERE data->>'shortName'='${code}' AND created_by='${username}'; DELETE FROM supplier_categories WHERE designation='${code}' AND created_by='${username}'; COMMIT;`],{cwd:root,stdio:['ignore','pipe','pipe'],timeout:20000})
    }
  } finally { if(userId) await admin(`/users/${userId}`,await adminToken(),{method:'DELETE'}) }
  console.log('Temporary supplier/category/user cleanup completed')
}
