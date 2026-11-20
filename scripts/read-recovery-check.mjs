// In-memory tests: no backend calls, fixtures, users or database writes.
import assert from 'node:assert/strict'
import {readFileSync} from 'node:fs'
import {stripTypeScriptTypes} from 'node:module'
const source=readFileSync(new URL('../frontend/src/readRecovery.ts',import.meta.url),'utf8')
const js=stripTypeScriptTypes(source,{mode:'transform'})
const {recoverRead,recoveryCount,cancelReads,HttpFailure}=await import('data:text/javascript;base64,'+Buffer.from(js).toString('base64'))
const options={fastDelays:[1,2,4],slowDelay:8,timeout:20}
let calls=0
const recovered=await recoverRead(async()=>new Response('',{status:++calls<4?503:200}),undefined,options)
assert.equal(recovered.status,200);assert.equal(calls,4);assert.equal(recoveryCount(),0)
for(const status of [400,401,403,404,409,422]){
 calls=0;assert.equal((await recoverRead(async()=>{calls++;return new Response('',{status})},undefined,options)).status,status);assert.equal(calls,1)
}
calls=0
await recoverRead(async()=>{if(++calls===1)throw new TypeError('offline');return new Response('ok')},undefined,options)
assert.equal(calls,2)
calls=0
await recoverRead(async()=>{
 if(++calls===1)return new Response(new ReadableStream({start(controller){controller.error(new TypeError('connection lost while reading body'))}}))
 return new Response('complete body')
},undefined,options)
assert.equal(calls,2)
calls=0
await recoverRead(async()=>{if(++calls===1)throw new HttpFailure(503);return new Response('ok')},undefined,options)
assert.equal(calls,2)
await assert.rejects(recoverRead(async()=>{throw new SyntaxError('invalid JSON')},undefined,options),SyntaxError)
const controller=new AbortController()
const stopped=recoverRead(async()=>new Response('',{status:503}),controller.signal,options)
setTimeout(()=>controller.abort(),3)
await assert.rejects(stopped,{name:'AbortError'});assert.equal(recoveryCount(),0)
const navigated=recoverRead(async()=>new Response('',{status:503}),undefined,options)
setTimeout(cancelReads,3)
await assert.rejects(navigated,{name:'AbortError'});assert.equal(recoveryCount(),0)
calls=0
const keepAlive=setInterval(()=>{},100)
try{await recoverRead(async signal=>{calls++;if(calls>1)return new Response('ok');return new Promise((resolve,reject)=>signal.addEventListener('abort',()=>reject(signal.reason),{once:true}))},undefined,{...options,timeout:5})}finally{clearInterval(keepAlive)}
assert.equal(calls,2)
console.log('PASS: transient recovery, terminal errors, network/token failure, abort, navigation, timeout; no data written')
