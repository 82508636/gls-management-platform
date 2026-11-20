import assert from 'node:assert/strict'
import {readFileSync} from 'node:fs'
import {stripTypeScriptTypes} from 'node:module'
const url=source=>'data:text/javascript;base64,'+Buffer.from(stripTypeScriptTypes(source,{mode:'transform'})).toString('base64')
const recoveryUrl=url(readFileSync(new URL('../frontend/src/readRecovery.ts',import.meta.url),'utf8'))
const source=readFileSync(new URL('../frontend/src/writeRecovery.ts',import.meta.url),'utf8').replace("'./readRecovery'",JSON.stringify(recoveryUrl))
const {recoverWrite}=await import(url(source))
const stored=new Map()
globalThis.sessionStorage={getItem:key=>stored.get(key)??null,setItem:(key,value)=>stored.set(key,value),removeItem:key=>stored.delete(key)}
const request=()=>new Request('http://test.local/api/items',{method:'POST',headers:{'Content-Type':'application/json'},body:'{"name":"US01 test"}'})
const completed=()=>Response.json({id:1},{status:201,headers:{'X-Operation-State':'COMPLETE'}})
let writes=0,queries=0,keys=[]
const lost=async req=>{
  keys.push(req.headers.get('Idempotency-Key'))
  if(req.headers.has('Idempotency-Status')){queries++;return completed()}
  writes++;throw new TypeError('response lost after commit')
}
const results=await Promise.all([recoverWrite(request(),'owner',lost),recoverWrite(request(),'owner',lost)])
assert.equal(writes,1);assert.equal(queries,1);assert.equal(new Set(keys).size,1)
assert.equal((await results[0].json()).id,1);assert.equal((await results[1].json()).id,1);assert.equal(stored.size,0)
await new Promise(resolve=>setTimeout(resolve,1010))

writes=0;queries=0
await assert.rejects(recoverWrite(request(),'owner',async req=>{
  if(req.headers.has('Idempotency-Status')){queries++;return new Response(null,{status:409,headers:{'X-Operation-State':'UNKNOWN'}})}
  writes++;throw new TypeError('unknown outcome')
}),/reenvio está bloqueado/)
assert.equal(stored.size,2)
await assert.rejects(recoverWrite(new Request('http://test.local/api/items',{method:'POST',headers:{'Content-Type':'application/json'},body:'{"name":"changed after uncertainty"}'}),'owner',async()=>{throw Error('Must not dispatch changed payload')}),/gravação por confirmar/)
await assert.rejects(recoverWrite(request(),'owner',async req=>{
  assert.equal(req.headers.get('Idempotency-Status'),'true');queries++
  return new Response(null,{status:409,headers:{'X-Operation-State':'UNKNOWN'}})
}),/reenvio está bloqueado/)
assert.equal(writes,1);assert.equal(queries,2)

// A definitive authorization denial must not remove the unresolved operation key.
await recoverWrite(request(),'owner',async()=>new Response(null,{status:403}))
assert.equal(stored.size,2)
await new Promise(resolve=>setTimeout(resolve,1010))

// Simulate reload: a fresh module reads the stored key and queries before writing.
const fresh=await import(url(source+'\nexport const reloadInstance = true'))
await fresh.recoverWrite(request(),'owner',async req=>{assert.equal(req.headers.get('Idempotency-Status'),'true');return completed()})
assert.equal(stored.size,0)

// If the first request never arrived, confirmed ABSENT can dispatch with SAME key.
keys=[];writes=0;queries=0
await recoverWrite(request(),'owner',async req=>{
  keys.push(req.headers.get('Idempotency-Key'))
  if(req.headers.has('Idempotency-Status')){queries++;return new Response(null,{status:404,headers:{'X-Operation-State':'ABSENT'}})}
  if(++writes===1)throw new TypeError('connection refused')
  return completed()
})
assert.equal(new Set(keys).size,1);assert.equal(writes,2);assert.equal(queries,1)

// Multipart boundaries change, but the persisted fingerprint stays stable.
const multipart=()=>{const form=new FormData();form.set('file',new Blob(['document'],{type:'text/plain'}),'test.txt');return new Request('http://test.local/api/documents',{method:'POST',body:form})}
await assert.rejects(recoverWrite(multipart(),'owner',async()=>new Response(null,{status:409,headers:{'X-Operation-State':'UNKNOWN'}})))
await fresh.recoverWrite(multipart(),'owner',async req=>{assert.equal(req.headers.get('Idempotency-Status'),'true');return completed()})
assert.equal(stored.size,0)
console.log('PASS: lost response, concurrent click, persistent unknown, denied access, reload, absent operation, multipart; no real data written')
let afterLogout=0
await assert.rejects(recoverWrite(request(),'logout-test',async()=>{afterLogout++;throw new DOMException('Session ended','AbortError')}),{name:'AbortError'})
assert.equal(afterLogout,1,'Session invalidation must not begin status requests')
