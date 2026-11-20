import {assertTestIsolation} from './assert-test-isolation.mjs'
assertTestIsolation()
import {execFileSync} from 'node:child_process'
import {createRequire} from 'node:module'
import {randomUUID} from 'node:crypto'
import {fileURLToPath} from 'node:url'
import assert from 'node:assert/strict'
const root=fileURLToPath(new URL('../',import.meta.url)),compose=['compose','-f','compose.yaml','-f','compose.test.yaml']
const config=JSON.parse(execFileSync('docker',[...compose,'config','--format','json'],{cwd:root,encoding:'utf8',stdio:['ignore','pipe','pipe']}))
const {chromium}=createRequire(new URL('../work/e2e-runtime/package.json',import.meta.url))('playwright')
const env=config.services.keycloak.environment,kc='http://localhost:8180',api='http://localhost:8090/api',username='e2e-replay-'+randomUUID(),password=randomUUID()+'Aa1!'
const token=await(await fetch(kc+'/realms/master/protocol/openid-connect/token',{method:'POST',body:new URLSearchParams({client_id:'admin-cli',grant_type:'password',username:env.KC_BOOTSTRAP_ADMIN_USERNAME,password:env.KC_BOOTSTRAP_ADMIN_PASSWORD})})).json()
const admin=(path,init={})=>fetch(kc+'/admin/realms/ltft'+path,{...init,headers:{Authorization:'Bearer '+token.access_token,'Content-Type':'application/json'}})
let id,browser,access
try{
 const user=await admin('/users',{method:'POST',body:JSON.stringify({username,enabled:true,emailVerified:true,email:username+'@example.test',firstName:'Test',lastName:'Replay',credentials:[{type:'password',value:password,temporary:false}]})});assert.equal(user.status,201);id=user.headers.get('location').split('/').pop()
 const role=await(await admin('/roles/ADMIN')).json();assert.equal((await admin(`/users/${id}/role-mappings/realm`,{method:'POST',body:JSON.stringify([role])})).status,204)
 browser=await chromium.launch({headless:true,executablePath:'C:/Program Files/Google/Chrome/Application/chrome.exe'});const page=await browser.newPage();page.setDefaultTimeout(60000)
 page.on('request',r=>{if(r.url().startsWith(api)&&r.headers().authorization)access=r.headers().authorization})
 await page.goto('http://localhost:5173/clientes');await page.getByRole('button',{name:'Login',exact:true}).click();await page.locator('input[name="username"]').fill(username);await page.locator('input[name="password"]').fill(password);await page.getByRole('button',{name:/Sign In|Entrar|Iniciar sessão/i}).click();await page.getByRole('heading',{name:'Clientes',exact:true}).waitFor();assert.ok(access)
 const key=randomUUID(),body=JSON.stringify({test:'Verificação inválida'}),headers={Authorization:access,'Content-Type':'application/json','Idempotency-Key':key}
 const first=await page.evaluate(async({api,headers,body})=>{const request=new Request(api+'/shipments/complete',{method:'POST',headers,body});const r=await fetch(request.clone());return {status:r.status,state:r.headers.get('x-operation-state')}},{api,headers,body})
 const second=await fetch(api+'/shipments/complete',{method:'POST',headers,body})
 console.log('First',first,'replay',{status:second.status,state:second.headers.get('x-operation-state')})
 assert.equal(first.status,400);assert.equal(second.status,400);assert.equal(second.headers.get('x-operation-state'),'COMPLETE')
 const changed=await fetch(api+'/shipments/complete',{method:'POST',headers,body:'{}'})
 assert.equal(changed.status,409);assert.equal(changed.headers.get('x-operation-state'),'CONFLICT')
 console.log('PASS browser-to-API replay without business data')
}finally{await browser?.close();if(id)await admin(`/users/${id}`,{method:'DELETE'})}
