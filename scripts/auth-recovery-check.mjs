// Contract checks against the real auth module, with in-memory OIDC/API responses.
// No real credentials or application records are used.
import assert from 'node:assert/strict'
import {readFileSync} from 'node:fs'
import {stripTypeScriptTypes} from 'node:module'

const moduleUrl = source => 'data:text/javascript;base64,' + Buffer.from(stripTypeScriptTypes(source,{mode:'transform'})).toString('base64')
globalThis.window = {location:{origin:'http://test.local'},addEventListener(){}}
const recoveryUrl = moduleUrl(readFileSync(new URL('../frontend/src/readRecovery.ts',import.meta.url),'utf8'))
const source = readFileSync(new URL('../frontend/src/auth.ts',import.meta.url),'utf8')
  .replace("'./readRecovery'", JSON.stringify(recoveryUrl))
  .replace("import {recoverWrite,clearWriteCache} from './writeRecovery'", "const recoverWrite = (request, owner, run) => run(request); const clearWriteCache = () => {}") // Write recovery has its own contract suite.
  .replaceAll('import.meta.env.', '({}).')
const auth = await import(moduleUrl(source + `
export {authenticatedFetch, clearTokens, session};
export function seedSession(exp: number) {accessToken='test-token';refreshToken='test-refresh';claims={exp};}
`))
const future = () => Math.floor(Date.now()/1000)+3600
const token = () => 'e30.'+Buffer.from(JSON.stringify({exp:future()})).toString('base64url')+'.test'
let apiCalls=0, tokenCalls=0
const realFetch=globalThis.fetch
try {
  auth.seedSession(future())
  globalThis.fetch = async input => {
    if(String(input).includes('/token')) {
      tokenCalls++
      return tokenCalls===1 ? new Response('',{status:503}) : Response.json({access_token:token()})
    }
    apiCalls++
    return apiCalls===1 ? new Response('',{status:401}) : Response.json({ok:true})
  }
  assert.equal((await auth.authenticatedFetch('http://test.local/api/data')).status,200)
  assert.equal(auth.session().authenticated,true)
  assert.equal(tokenCalls,1) // Valid access token succeeds on the next read attempt.
  assert.equal(apiCalls,2)

  // Writes are never replayed after ambiguous network/5xx failures.
  for(const failure of ['network','server']) {
    apiCalls=0
    globalThis.fetch=async()=>{apiCalls++;if(failure==='network')throw new TypeError('lost response');return new Response('',{status:503})}
    if(failure==='network') await assert.rejects(auth.authenticatedFetch('http://test.local/api/data',{method:'POST',body:'{}'}),TypeError)
    else assert.equal((await auth.authenticatedFetch('http://test.local/api/data',{method:'POST',body:'{}'})).status,503)
    assert.equal(apiCalls,1)
  }

  // The customer quote POST is an idempotent calculation, not a write.
  apiCalls=0
  globalThis.fetch=async(input,init)=>{
    apiCalls++;assert.equal(init.body,'{"parcelCount":2}');assert.equal(init.method,'POST')
    return apiCalls===1?new Response('',{status:503}):Response.json({chargeableWeightKg:2.52})
  }
  assert.equal((await auth.authenticatedFetch('http://test.local/api/pricing/customers/client/quote',{method:'POST',body:'{"parcelCount":2}'})).status,200)
  assert.equal(apiCalls,2)

  // Request headers survive authorization injection.
  globalThis.fetch=async(input,init)=>{
    assert.equal(new Headers(init.headers).get('Content-Type'),'application/json')
    assert.equal(new Headers(init.headers).get('Authorization'),'Bearer test-token')
    return new Response('',{status:200})
  }
  await auth.authenticatedFetch(new Request('http://test.local/api/data',{method:'POST',headers:{'Content-Type':'application/json'},body:'{}'}))

  // Concurrent expired-token reads share one refresh.
  auth.seedSession(1);tokenCalls=0;apiCalls=0
  globalThis.fetch=async input=>{
    if(String(input).includes('/token')){tokenCalls++;await new Promise(resolve=>setTimeout(resolve,5));return Response.json({access_token:token()})}
    apiCalls++;return Response.json({ok:true})
  }
  await Promise.all([auth.authenticatedFetch('http://test.local/api/a'),auth.authenticatedFetch('http://test.local/api/b')])
  assert.equal(tokenCalls,1);assert.equal(apiCalls,2)

  // Logout/invalidation unmounts protected content via the session notification.
  // A refresh that completes later must not restore tokens or send API requests.
  auth.seedSession(1);apiCalls=0
  let releaseRefresh
  globalThis.fetch=async input=>{
    if(String(input).includes('/token'))return new Promise(resolve=>{releaseRefresh=()=>resolve(Response.json({access_token:token()}))})
    apiCalls++;return Response.json({ok:true})
  }
  let invalidations=0
  const unsubscribe=auth.subscribeSession(session=>{assert.equal(session.authenticated,false);invalidations++})
  const pending=auth.authenticatedFetch('http://test.local/api/data')
  await new Promise(resolve=>setTimeout(resolve,0))
  auth.clearTokens();releaseRefresh()
  await assert.rejects(pending,{name:'AbortError'})
  assert.equal(apiCalls,0);assert.equal(auth.session().authenticated,false);assert.equal(invalidations,1)

  auth.seedSession(1)
  globalThis.fetch=async()=>new Response('',{status:400})
  await assert.rejects(auth.authenticatedFetch('http://test.local/api/data'))
  assert.equal(auth.session().authenticated,false);assert.equal(invalidations,2)
  unsubscribe()
  console.log('PASS: transient refresh, non-replayed writes, Request headers, single-flight refresh, invalidation and late refresh protection')
} finally {globalThis.fetch=realFetch}
