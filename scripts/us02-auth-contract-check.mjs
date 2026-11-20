import assert from 'node:assert/strict'
import {readFileSync} from 'node:fs'
import {stripTypeScriptTypes} from 'node:module'
const moduleUrl=source=>'data:text/javascript;base64,'+Buffer.from(stripTypeScriptTypes(source,{mode:'transform'})).toString('base64')
const storage=new Map()
globalThis.sessionStorage={getItem:key=>storage.get(key)??null,setItem:(key,value)=>storage.set(key,value),removeItem:key=>storage.delete(key)}
globalThis.window={location:{origin:'http://test.local',href:'http://test.local/'},history:{replaceState(_state,_title,path){window.location.href=new URL(path,window.location.origin).href}},addEventListener(){}}
const recoveryUrl=moduleUrl(readFileSync(new URL('../frontend/src/readRecovery.ts',import.meta.url),'utf8'))
const source=readFileSync(new URL('../frontend/src/auth.ts',import.meta.url),'utf8')
 .replace("'./readRecovery'",JSON.stringify(recoveryUrl))
 .replace("import {recoverWrite,clearWriteCache} from './writeRecovery'","const recoverWrite=(request,owner,run)=>run(request);const clearWriteCache=()=>{}")
 .replaceAll('import.meta.env.','({}).')
const auth=await import(moduleUrl(source+'\nexport {safeReturnPath,handleAuthorizationCallback};'))
for(const path of ['//evil.test','/\\evil.test','https://evil.test','/\nevil'])assert.equal(auth.safeReturnPath(path),'/clientes')
assert.equal(auth.safeReturnPath('/entidades/pontos-pickup?code=RT#error'),'/entidades/pontos-pickup?code=RT#error')
const seed=()=>{storage.set('oidc_state','expected');storage.set('oidc_verifier','verifier');storage.set('oidc_mode','silent');storage.set('oidc_return_path','/clientes?q=RT#lista')}
seed()
await assert.rejects(auth.handleAuthorizationCallback(new URL('http://test.local/?state=wrong&code=test'),'test',null),/Invalid OIDC callback/)
assert.equal(storage.has('oidc_verifier'),false)
seed()
await auth.handleAuthorizationCallback(new URL('http://test.local/?state=expected&error=login_required'),null,'login_required')
assert.equal(window.location.href,'http://test.local/clientes?q=RT#lista')
storage.set('oidc_skip_silent_once','true')
window.location.href='http://test.local/clientes?code=ordinary-filter&error=ordinary-filter'
for(let i=0;i<3;i++)assert.equal((await auth.initializeAuth()).authenticated,false)
assert.equal(storage.get('oidc_skip_silent_once'),'true')
console.log('PASS: same-origin return paths, callback state validation, expired SSO return path, business query parameters and persistent logout')
