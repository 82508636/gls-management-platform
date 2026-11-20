import {assertTestIsolation} from './assert-test-isolation.mjs'
assertTestIsolation()
// Real browser + local Keycloak. Creates/removes only its own temporary user.
import {execFileSync} from 'node:child_process'
import {createRequire} from 'node:module'
import {randomBytes} from 'node:crypto'
import {fileURLToPath} from 'node:url'
import assert from 'node:assert/strict'
const root=fileURLToPath(new URL('../',import.meta.url))
const config=JSON.parse(execFileSync('docker',['compose','-f','compose.yaml','-f','compose.test.yaml','config','--format','json'],{cwd:root,encoding:'utf8',stdio:['ignore','pipe','pipe']}))
assert.equal(config.name,'gls-management-platform-test')
const {chromium}=createRequire(new URL('../work/e2e-runtime/package.json',import.meta.url))('playwright')
const username=`e2e-us02-${randomBytes(8).toString('hex')}`,password=`Test-${randomBytes(20).toString('base64url')}!aA1`
const kc='http://localhost:8180',app='http://localhost:5173'
let browser,userId,adminAccess,release
async function renewAdmin(){
 const env=config.services.keycloak.environment
 const token=await fetch(`${kc}/realms/master/protocol/openid-connect/token`,{method:'POST',body:new URLSearchParams({client_id:'admin-cli',grant_type:'password',username:env.KC_BOOTSTRAP_ADMIN_USERNAME,password:env.KC_BOOTSTRAP_ADMIN_PASSWORD}),signal:AbortSignal.timeout(60000)})
 assert.equal(token.status,200);adminAccess=(await token.json()).access_token
}
async function admin(path,init={}) {
 const request=()=>fetch(`${kc}/admin/realms/ltft${path}`,{...init,headers:{Authorization:`Bearer ${adminAccess}`,'Content-Type':'application/json'},signal:AbortSignal.timeout(60000)})
 let response=await request()
 if(response.status===401){await renewAdmin();response=await request()}
 assert.ok(response.ok,`Admin status ${response.status}`);return response
}
try {
 await renewAdmin()
 const created=await admin('/users',{method:'POST',body:JSON.stringify({username,enabled:true,emailVerified:true,email:`${username}@example.test`,firstName:'US02',lastName:'Test',credentials:[{type:'password',value:password,temporary:false}]})})
 userId=created.headers.get('location').split('/').pop()
 const role=await (await admin('/roles/ADMIN')).json()
 await admin(`/users/${userId}/role-mappings/realm`,{method:'POST',body:JSON.stringify([role])})
 browser=await chromium.launch({headless:true,executablePath:'C:/Program Files/Google/Chrome/Application/chrome.exe'})
 const page=await browser.newPage()
 page.setDefaultTimeout(60000)
 const path='/entidades/pontos-pickup?code=RT&error=filtro#lista'
 const protectedHeading=()=>page.getByRole('heading',{name:'Pontos Pickup',exact:true})
 const login=async()=>{
  await page.getByRole('button',{name:'Login',exact:true}).click()
  await page.locator('input[name="username"]').fill(username)
  await page.locator('input[name="password"]').fill(password)
  await page.getByRole('button',{name:/Sign In|Entrar|Iniciar sessão/i}).click()
  await protectedHeading().waitFor()
 }
 await page.goto(app+path);await login()
 assert.equal(page.url(),app+path)
 // Pause the actual code exchange: the app must stay in recovery, not Login.
 let intercepted
 const ready=new Promise(resolve=>{intercepted=resolve})
 const gate=new Promise(resolve=>{release=resolve})
 await page.route(kc+'/realms/ltft/protocol/openid-connect/token',async route=>{
  intercepted();await gate;await route.continue().catch(()=>{})
 })
 await page.reload();await ready
 await page.getByRole('status').filter({hasText:'A recuperar sessão'}).waitFor()
 assert.equal(await page.getByRole('button',{name:'Login',exact:true}).count(),0)
 release();await protectedHeading().waitFor()
 await page.unrouteAll({behavior:'wait'})
 assert.equal(page.url(),app+path)
 console.log('PASS valid SSO refresh: loading indicator, no Login, exact path/query/hash retained')
 // Expired/revoked server SSO requires Login, while retaining the destination.
 await admin(`/users/${userId}/logout`,{method:'POST'})
 await page.reload();await page.getByRole('button',{name:'Login',exact:true}).waitFor()
 assert.equal(await protectedHeading().count(),0);assert.equal(page.url(),app+path)
 await login()
 // Simulate unavailable provider logout. Local protection must still hold on
 // repeated refreshes, even though the provider's SSO cookie remains valid.
 await page.route(kc+'/realms/ltft/protocol/openid-connect/logout?**',route=>route.fulfill({status:503,contentType:'text/html',body:'<p>Test: logout provider unavailable</p>'}))
 await page.locator('.user-menu summary').click()
 await page.getByRole('button',{name:'Terminar sessão',exact:true}).click()
 await page.waitForURL(url=>url.pathname.endsWith('/logout'))
 for(let i=0;i<2;i++){
  await page.goto(app+path)
  await page.getByRole('button',{name:'Login',exact:true}).waitFor()
  assert.equal(await protectedHeading().count(),0)
  assert.equal(page.url(),app+path)
 }
 console.log('PASS expired SSO requires Login; explicit logout blocks protected pages across repeated refreshes')
} catch(error) {
 console.error('FAIL US02:',error.name,String(error.message).replace(/Bearer\s+\S+/g,'Bearer [redacted]').slice(0,500))
 process.exitCode=1
} finally {
 release?.()
 await browser?.close()
 if(userId){await admin(`/users/${userId}`,{method:'DELETE'});console.log('Removed temporary US02 user')}
}
