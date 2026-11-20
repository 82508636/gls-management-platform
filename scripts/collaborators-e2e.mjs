import {assertTestIsolation} from './assert-test-isolation.mjs'
assertTestIsolation()
// Local development test; cleans only its own random collaborator and Keycloak accounts.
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
const suffix=randomBytes(8).toString('hex'), username=`e2e-collab-${suffix}`, code=`E2E_${suffix.toUpperCase()}`
const password=`Test-${randomBytes(20).toString('base64url')}!aA1`
const kc='http://localhost:8180', app='http://localhost:5173', gateway='http://localhost:8090'
let userId, browser, page, joinerId
const joinerName=`e2e-account-${suffix}`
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
  const user=await admin('/users',token,{method:'POST',body:JSON.stringify({username,enabled:true,emailVerified:true,email:`${username}@example.test`,firstName:'E2E',lastName:'Collaborators',credentials:[{type:'password',value:password,temporary:false}]})})
  userId=user.headers.get('location').split('/').pop()
  const role=await (await admin('/roles/ADMIN',token)).json()
  await admin(`/users/${userId}/role-mappings/realm`,token,{method:'POST',body:JSON.stringify([role])})
  browser=await chromium.launch({headless:true,executablePath:process.env.PLAYWRIGHT_EXECUTABLE_PATH??'C:/Program Files/Google/Chrome/Application/chrome.exe'})
  page=await browser.newPage({viewport:{width:1440,height:960}})
  page.setDefaultTimeout(20000)
  page.on('pageerror',error=>console.error('Browser error:',error.message))
  let accessToken
  page.on('request',r=>{if(r.url().startsWith(`${gateway}/api/collaborators`)) accessToken=r.headers().authorization})


  await page.goto(`${app}/entidades/colaboradores/create`)
  await page.getByRole('button',{name:'Login',exact:true}).click()
  await page.getByLabel(/Username|Utilizador|Email/i).fill(username)
  await page.locator('input[name="password"]').fill(password)
  await page.getByRole('button',{name:/Sign In|Entrar|Iniciar sessão/i}).click()
  await page.waitForURL(url=>url.origin===app,{timeout:30000})
  await page.locator('header details.user-menu').waitFor({timeout:30000})
  if(process.argv.includes('--shipments'))await (await import('./shipments-page-check.mjs')).checkShipmentsPage(page,app,gateway,root)
  await page.goto(`${app}/entidades/colaboradores/create`)
  await page.getByRole('button',{name:'Guardar colaborador',exact:true}).click()
  assert.equal(await page.locator('input[name="fullName"]:invalid').count(),1,'Native required name validation')
  await page.locator('input[name="fullName"]').fill(code)
  await page.locator('select[name="accountProfileId"]').selectOption('DRIVER')
  await page.locator('select[name="agency"]').selectOption('LTFT')
  await page.locator('select[name="professionalCategoryId"]').selectOption('2')
  await page.locator('input[name="companyEmail"]').fill(`${username}@example.test`)
  await page.locator('input[name="companyMobile"]').fill('900000000')
  await page.locator('input[name="address"]').fill('Morada E2E')
  await page.locator('input[name="admissionDate"]').fill('2026-01-01')
  await page.locator('input[name="iban"]').fill('PT50 0002 0123 12345678901 54')
  await page.getByLabel('Notas e observações',{exact:true}).fill('Notas temporárias')
  await page.screenshot({path:`${root}/work/runtime/collaborator-form.png`,fullPage:true})
  const createdResponse=page.waitForResponse(r=>r.url()===`${gateway}/api/collaborators` && r.request().method()==='POST')
  await page.getByRole('button',{name:'Guardar colaborador',exact:true}).click()
  const response=await createdResponse
  assert.equal(response.status(),201,'Create collaborator through gateway')
  const collaborator=await response.json()
  assert.equal(collaborator.data.accountProfileId,'DRIVER');assert.equal(collaborator.data.professionalCategoryId,'2')
  assert.equal(collaborator.createdBy,username);assert.equal(collaborator.data.details.iban,'PT50000201231234567890154')
  await page.waitForURL(`${app}/entidades/colaboradores`)
  await page.reload()
  await page.getByPlaceholder('Pesquisar…',{exact:true}).fill(code)
  await page.getByRole('button',{name:'Pesquisar',exact:true}).click()
  const row=page.locator('tbody tr').filter({hasText:code})
  await row.getByRole('button',{name:'Consultar',exact:true}).click()
  const details=page.getByRole('dialog')
  await details.getByLabel('Notas e observações',{exact:true}).waitFor()
  assert.equal(await details.getByLabel('Notas e observações',{exact:true}).inputValue(),'Notas temporárias')
  assert.equal(await details.getByLabel('IBAN',{exact:true}).inputValue(),'PT50000201231234567890154')
  const beforePersonal=await (await fetch(`${gateway}/api/collaborators/${collaborator.id}`,{headers:{Authorization:accessToken},signal:AbortSignal.timeout(20000)})).json()
  await details.getByLabel('Localidade',{exact:true}).fill('Localidade E2E revista')
  await details.getByLabel('Género',{exact:true}).selectOption('Outro')
  await details.getByLabel('Estado civil',{exact:true}).selectOption('União de facto')
  const personalResponse=page.waitForResponse(r=>r.url()===`${gateway}/api/collaborators/${collaborator.id}/personal-data`&&r.request().method()==='PUT')
  await details.getByRole('button',{name:'Guardar dados pessoais',exact:true}).click()
  assert.equal((await personalResponse).status(),200)
  const personalRead=await (await fetch(`${gateway}/api/collaborators/${collaborator.id}`,{headers:{Authorization:accessToken},signal:AbortSignal.timeout(20000)})).json()
  assert.equal(personalRead.data.details.locality,'Localidade E2E revista')
  assert.equal(personalRead.data.details.gender,'Outro')
  assert.equal(personalRead.data.details.civilStatus,'União de facto')
  assert.equal(personalRead.data.accountProfileId,'DRIVER')
  const stalePersonal=await fetch(`${gateway}/api/collaborators/${collaborator.id}/personal-data`,{method:'PUT',headers:{Authorization:accessToken,'Content-Type':'application/json'},body:JSON.stringify({fullName:beforePersonal.data.fullName,updatedAt:beforePersonal.updatedAt,details:beforePersonal.data.details}),signal:AbortSignal.timeout(20000)})
  assert.equal(stalePersonal.status,409)
  console.log('PASS personal edit: persisted locality, unchanged profile, stale update 409')
  assert.equal(await details.locator('nav .hr-section-icon').count(),6)
  assert(!(await details.locator('header').innerText()).includes('Dados guardados'))
  await page.screenshot({path:`${root}/work/runtime/collaborator-personal-edit.png`})
  if(process.argv.includes('--dossier')){
    const {testDossier}=await import('./collaborator-dossier-e2e.mjs')
    await testDossier({page,collaboratorId:collaborator.id,collaboratorName:collaborator.data.fullName,authorization:accessToken,gateway,root})
  }
  await details.getByRole('button',{name:'Fechar',exact:true}).click()
  const headers={Authorization:accessToken,'Content-Type':'application/json'}
  const invalid=await fetch(`${gateway}/api/collaborators`,{method:'POST',headers,body:JSON.stringify({...collaborator.data,details:{...collaborator.data.details,terminationDate:'2025-01-01'}}),signal:AbortSignal.timeout(20000)})
  assert.equal(invalid.status,422,'Invalid dates rejected')
  const missingProfile=await fetch(`${gateway}/api/collaborators`,{method:'POST',headers,body:JSON.stringify({...collaborator.data,accountProfileId:'CUSTOMER'}),signal:AbortSignal.timeout(20000)})
  assert.equal(missingProfile.status,422,'Customer is not a collaborator profile')
  const accountBefore=await (await admin(`/users?username=${encodeURIComponent(joinerName)}&exact=true`,await adminToken())).json()
  assert.equal(accountBefore.length,0,'New username is absent before explicit account creation')
  await page.getByRole('button',{name:'Abrir menu de navegação',exact:true}).focus()
  await page.getByRole('button',{name:'Abrir menu de navegação',exact:true}).press('Enter')
  await page.getByRole('button',{name:'Utilizadores',exact:true}).click()
  const pendingAccount=page.locator('tbody tr').filter({hasText:code})
  await pendingAccount.getByText('Sem conta / acesso inativo',{exact:true}).waitFor()
  await pendingAccount.getByRole('button',{name:'Criar conta no Keycloak',exact:true}).click()
  const accountDialog=page.getByRole('dialog',{name:'Criar conta no Keycloak'})
  await accountDialog.getByLabel('Nome',{exact:true}).fill('E2E')
  await accountDialog.getByLabel('Apelido',{exact:true}).fill('Colaborador')
  await accountDialog.getByLabel('Username',{exact:true}).fill(joinerName)
  await accountDialog.getByLabel('Email',{exact:true}).fill(`${joinerName}@example.test`)
  await accountDialog.getByLabel('Perfil',{exact:true}).selectOption('DRIVER')
  await page.screenshot({path:`${root}/work/runtime/collaborator-account-form.png`})
  await accountDialog.getByLabel('Password',{exact:true}).fill(password)
  await accountDialog.getByLabel('Confirmar password',{exact:true}).fill('Different-Password-123!')
  await accountDialog.getByRole('button',{name:'Confirmar e criar conta',exact:true}).click()
  await accountDialog.getByText('As passwords não coincidem.',{exact:true}).waitFor()
  await accountDialog.getByLabel('Confirmar password',{exact:true}).fill(password)
  await accountDialog.getByRole('button',{name:'Mostrar password',exact:true}).click()
  assert.equal(await accountDialog.getByLabel('Password',{exact:true}).getAttribute('type'),'text')
  await accountDialog.getByRole('button',{name:'Ocultar password',exact:true}).click()
  await accountDialog.getByLabel('Obrigar a alterar a password no primeiro login').uncheck()
  const joinerResponse=page.waitForResponse(r=>r.url()===`${gateway}/api/admin/users` && r.request().method()==='POST')
  await accountDialog.getByRole('button',{name:'Confirmar e criar conta',exact:true}).click()
  assert.equal((await joinerResponse).status(),201,'Create Keycloak account through existing JML')
  const accounts=await (await admin(`/users?username=${encodeURIComponent(joinerName)}&exact=true`,await adminToken())).json()
  assert.equal(accounts.length,1);joinerId=accounts[0].id
  assert.equal(accounts[0].enabled,true)
  assert(!accounts[0].requiredActions?.includes('UPDATE_PASSWORD'),'Permanent password does not require a change')
  const linksResponse=await fetch(`${gateway}/api/admin/users/collaborator-links`,{headers,signal:AbortSignal.timeout(20000)})
  assert.equal(linksResponse.status,200)
  assert((await linksResponse.json()).some(link=>link.collaboratorId===collaborator.id && link.userId===joinerId),'Persistent account link')
  const duplicate=await fetch(`${gateway}/api/admin/users`,{method:'POST',headers,body:JSON.stringify({collaboratorId:collaborator.id,username:`${joinerName}-duplicate`,email:`${joinerName}-duplicate@example.test`,firstName:'E2E',lastName:'Duplicate',role:'DRIVER',temporaryPassword:password}),signal:AbortSignal.timeout(20000)})
  assert.equal(duplicate.status,409,'Duplicate account for collaborator blocked')
  await page.reload()
  const linkedRow=page.locator('tbody tr').filter({hasText:joinerName})
  await linkedRow.getByText('Acesso ativo',{exact:true}).waitFor()
  await linkedRow.getByRole('button',{name:'DRIVER · Ver perfil',exact:true}).click()
  await page.getByRole('dialog').getByLabel('Perfil de acesso').selectOption('OPERATOR')
  await page.getByRole('dialog').getByRole('button',{name:'Guardar perfil',exact:true}).click()
  await linkedRow.getByRole('button',{name:'OPERATOR · Ver perfil',exact:true}).waitFor()
  const assigned=await (await admin(`/users/${joinerId}/role-mappings/realm`,await adminToken())).json()
  assert(assigned.some(role=>role.name==='OPERATOR'))
  await page.goto(`${app}/entidades/colaboradores/create`)
  await page.setViewportSize({width:390,height:844})
  const saveButton=page.getByRole('button',{name:'Guardar colaborador',exact:true})
  await saveButton.scrollIntoViewIfNeeded()
  await page.screenshot({path:`${root}/work/runtime/collaborator-mobile.png`})
  assert(await saveButton.isVisible())
  console.log('PASS collaborators: persisted create/search/detail; audit/validation; pending access list; password confirmation/visibility; Keycloak creation with permanent password; persistent account link; duplicate 409; profile DRIVER to OPERATOR; mobile save button')
} catch(error) {
  if(page) await page.screenshot({path:`${root}/work/runtime/collaborator-failure.png`,fullPage:true}).catch(()=>{})
  throw error
} finally {
  if(browser)await browser.close()
  try {
    if(userId) {
      const db=config.services['workforce-postgres'].environment
      assert(/^E2E_[A-F0-9]{16}$/.test(code));assert(/^e2e-collab-[a-f0-9]{16}$/.test(username))
      assert(/^[a-f0-9-]{36}$/.test(userId))
      const identityDb=config.services['identity-postgres'].environment
      execFileSync('docker',[...compose,'exec','-T','identity-postgres','psql','-U',identityDb.POSTGRES_USER,'-d',identityDb.POSTGRES_DB,'-v','ON_ERROR_STOP=1','-c',`DELETE FROM collaborator_accounts WHERE created_by='${userId}'`],{cwd:root,stdio:['ignore','pipe','pipe'],timeout:20000})
      execFileSync('docker',[...compose,'exec','-T','workforce-postgres','psql','-U',db.POSTGRES_USER,'-d',db.POSTGRES_DB,'-v','ON_ERROR_STOP=1','-c',`DELETE FROM collaborators WHERE full_name='${code}' AND created_by='${username}'`],{cwd:root,stdio:['ignore','pipe','pipe'],timeout:20000})
    }
  } finally {
    const token=await adminToken()
    const accounts=await (await admin(`/users?username=${encodeURIComponent(joinerName)}&exact=true`,token)).json()
    for(const account of accounts) {assert.equal(account.username,joinerName);await admin(`/users/${account.id}`,token,{method:'DELETE'})}
    if(userId)await admin(`/users/${userId}`,token,{method:'DELETE'})
  }
  console.log('Temporary collaborator and Keycloak accounts cleaned up; JML audit retained')
}
