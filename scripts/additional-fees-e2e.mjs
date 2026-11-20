import {assertTestIsolation} from './assert-test-isolation.mjs'
assertTestIsolation()
// Local smoke test: real OIDC, browser and database. Cleans only its own temporary fee/user.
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
const suffix=randomBytes(8).toString('hex'), username=`e2e-fees-${suffix}`, code=`E2E_${suffix.toUpperCase()}`
const password=`Test-${randomBytes(20).toString('base64url')}!aA1`
const kc='http://localhost:8180', app='http://localhost:5173', gateway='http://localhost:8090'
let userId, browser, created=false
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
  const user=await admin('/users',token,{method:'POST',body:JSON.stringify({username,enabled:true,emailVerified:true,email:`${username}@example.test`,firstName:'E2E',lastName:'Fees',credentials:[{type:'password',value:password,temporary:false}]})})
  userId=user.headers.get('location').split('/').pop()
  const role=await (await admin('/roles/ADMIN',token)).json()
  await admin(`/users/${userId}/role-mappings/realm`,token,{method:'POST',body:JSON.stringify([role])})
  browser=await chromium.launch({headless:true,executablePath:process.env.PLAYWRIGHT_EXECUTABLE_PATH??'C:/Program Files/Google/Chrome/Application/chrome.exe'})
  const page=await browser.newPage({viewport:{width:1440,height:960}})
  let accessToken
  page.on('request',r=>{if(r.url().startsWith(`${gateway}/api/additional-fees`)) accessToken=r.headers().authorization})
  await page.goto(`${app}/configuracao/taxas-adicionais`)
  await page.getByRole('button',{name:'Login',exact:true}).click()
  await page.getByLabel(/Username|Utilizador|Email/i).fill(username)
  await page.locator('input[name="password"]').fill(password)
  await page.getByRole('button',{name:/Sign In|Entrar|Iniciar sessão/i}).click()
  await page.waitForURL(url=>url.origin===app,{timeout:30000})
  await page.locator('header details.user-menu').waitFor({timeout:30000})
  await page.goto(`${app}/configuracao/taxas-adicionais`)
  await page.getByRole('button',{name:'+ Novo',exact:true}).click({timeout:30000})
  const modal=page.getByRole('dialog')
  await modal.getByLabel('Código *',{exact:true}).fill(code)
  await modal.getByLabel('Designação interna *',{exact:true}).fill('Taxa teste de configuração')
  await modal.getByLabel('Designação para clientes *',{exact:true}).fill('Taxa teste cliente')
  await modal.getByLabel('Preço da regra 1',{exact:true}).fill('6.25')
  assert.equal(await modal.getByLabel('Serviço da regra 1',{exact:true}).inputValue(),'')
  assert.equal(await modal.getByLabel('Fornecedor da regra 1',{exact:true}).inputValue(),'')
  assert.equal(await modal.getByLabel('Zona da regra 1',{exact:true}).inputValue(),'')
  await modal.getByRole('button',{name:'Adicionar linha'}).click()
  await modal.getByLabel('Fornecedor da regra 2',{exact:true}).selectOption('GLS_FAFE')
  await modal.getByLabel('Preço da regra 2',{exact:true}).fill('7.50')
  await page.screenshot({path:`${root}/work/runtime/fees-prices-desktop.png`})
  await modal.getByRole('button',{name:'Ativação automática e personalização'}).click()
  await modal.getByRole('button',{name:'Adicionar condição'}).click()
  await modal.getByLabel('Valor da condição 1',{exact:true}).fill('40')
  await modal.getByLabel('Designação curta',{exact:true}).fill('Teste')
  await modal.getByLabel('Ativar Janela de envios',{exact:true}).check()
  await modal.getByLabel('Permitir personalizar o preço para cada cliente').check()
  await page.screenshot({path:`${root}/work/runtime/fees-automation-desktop.png`})
  const saved=page.waitForResponse(r=>r.url()===`${gateway}/api/additional-fees` && r.request().method()==='POST')
  await modal.getByRole('button',{name:'Gravar',exact:true}).click()
  const result=await saved
  assert.equal(result.status(),201,'Fee create through gateway')
  created=true
  const fee=await result.json()
  assert.equal(fee.configuration.priceRules[0].supplier,null)
  assert.equal(fee.configuration.priceRules[1].supplier,'GLS_FAFE')
  assert.equal(fee.configuration.conditions[0].value,'40')
  assert.equal(fee.createdBy,username)
  await modal.waitFor({state:'detached'})
  await page.reload()
  await page.getByPlaceholder('Código ou designação').fill(code)
  const row=page.locator('tbody tr').filter({hasText:code})
  await row.getByRole('button',{name:'Editar',exact:true}).click()
  assert.equal(await modal.getByLabel('Preço da regra 1',{exact:true}).inputValue(),'6.25')
  await modal.getByLabel('Taxa ativa',{exact:true}).uncheck()
  const updated=page.waitForResponse(r=>r.url().endsWith(`/additional-fees/${fee.id}`) && r.request().method()==='PUT')
  await modal.getByRole('button',{name:'Gravar',exact:true}).click()
  const update=await updated; assert.equal(update.status(),200)
  assert.equal((await update.json()).configuration.active,false)
  const stale=await fetch(`${gateway}/api/additional-fees/${fee.id}`,{method:'PUT',headers:{Authorization:accessToken,'Content-Type':'application/json'},body:JSON.stringify({...fee.configuration,version:fee.version})})
  assert.equal(stale.status,409,'Stale version must not overwrite changes')
  await page.setViewportSize({width:390,height:844})
  await row.getByRole('button',{name:'Editar',exact:true}).click()
  const bounds=await modal.boundingBox()
  assert(bounds.x>=0 && bounds.x+bounds.width<=391,'Modal stays inside mobile viewport')
  await page.screenshot({path:`${root}/work/runtime/fees-mobile.png`})
  console.log('PASS additional fees: real OIDC, create, wildcard/supplier rules, conditions, reload persistence, audit, update, stale version 409 and mobile viewport')
} finally {
  if(browser) await browser.close()
  try {
    if(created) {
      const db=config.services['catalog-postgres'].environment
      assert(/^E2E_[A-F0-9]{16}$/.test(code)); assert(/^e2e-fees-[a-f0-9]{16}$/.test(username))
      execFileSync('docker',[...compose,'exec','-T','catalog-postgres','psql','-U',db.POSTGRES_USER,'-d',db.POSTGRES_DB,'-v','ON_ERROR_STOP=1','-c',`DELETE FROM additional_fees WHERE code='${code}' AND created_by='${username}'`],{cwd:root,stdio:['ignore','pipe','pipe'],timeout:20000})
    }
  } finally { if(userId) await admin(`/users/${userId}`,await adminToken(),{method:'DELETE'}) }
  console.log('Temporary fee/user cleanup completed')
}
