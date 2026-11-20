import {recoverRead,markRecovering,HttpFailure} from './readRecovery'

// Storage contains only a request hash and random operation key, never payloads,
// personal data or credentials. Retain unresolved keys across page refreshes.
const inFlight=new Map<string,Promise<Response>>()
const prefix='ltft-operation:'
export function clearWriteCache() { inFlight.clear() }
async function hash(value: string | ArrayBuffer) {
  const digest=await crypto.subtle.digest('SHA-256',typeof value==='string'?new TextEncoder().encode(value):value)
  return Array.from(new Uint8Array(digest),byte=>byte.toString(16).padStart(2,'0')).join('')
}
async function fingerprint(request: Request, owner: string) {
  let contentType=request.headers.get('Content-Type')??'', bodyHash:string
  if(contentType.startsWith('multipart/form-data')) {
    const parts=[]
    for(const [name,value] of await request.clone().formData())parts.push([name,typeof value==='string'?value:[value.name,value.type,await hash(await value.arrayBuffer())]])
    contentType='multipart/form-data';bodyHash=await hash(JSON.stringify(parts))
  } else bodyHash=await hash(await request.clone().arrayBuffer())
  return hash([owner,request.method,request.url,contentType,bodyHash].join('\n'))
}

export async function recoverWrite(request: Request, owner: string, run: (request: Request)=>Promise<Response>) {
  const id=prefix+await fingerprint(request,owner)
  let pending=inFlight.get(id)
  if(!pending) {
    const scope=prefix+'scope:'+await hash([owner,request.method,request.url].join('\n'))
    pending=inFlight.get(id)
    if(pending)return (await pending).clone()
    pending=execute(id,scope,request,run)
    inFlight.set(id,pending)
    // Hashing the second click may finish just after the first response. Keep a
    // short success window so this is still the same user operation.
    void pending.then(()=>setTimeout(()=>{if(inFlight.get(id)===pending)inFlight.delete(id)},1000),()=>inFlight.delete(id))
  }
  return (await pending).clone()
}
async function execute(id: string, scope: string, request: Request, run: (request: Request)=>Promise<Response>) {
  const unresolved=sessionStorage.getItem(scope)
  if(unresolved&&unresolved!==id)throw new Error('Existe uma gravação por confirmar nesta área. Não serão enviadas alterações diferentes enquanto o resultado anterior não for confirmado.')
  const previous=sessionStorage.getItem(id)
  const key=previous??request.headers.get('Idempotency-Key')??crypto.randomUUID()
  sessionStorage.setItem(id,key) // Fail closed if persistence is unavailable.
  sessionStorage.setItem(scope,id)
  const clear=()=>{sessionStorage.removeItem(id);sessionStorage.removeItem(scope)}
  const send=async(status: boolean, signal: AbortSignal)=>{
    const headers=new Headers(request.headers);headers.set('Idempotency-Key',key)
    if(status)headers.set('Idempotency-Status','true');else headers.delete('Idempotency-Status')
    const response=await run(new Request(request.clone(),{headers,signal}))
    const body=response.body?await response.arrayBuffer():null
    return new Response(body,{status:response.status,statusText:response.statusText,headers:response.headers})
  }
  const finish=(response:Response)=>{
    const state=response.headers.get('X-Operation-State')
    if(state==='UNKNOWN'||state==='CONFLICT')throw new Error('Resultado da gravação por confirmar. O reenvio está bloqueado para evitar duplicados. Consulte a lista antes de efetuar outra operação.')
    // Authorization failures are definitive but never discard an uncertain key.
    if(state==='COMPLETE'||(!previous&&response.status>=400&&response.status<500&&!['ABSENT','DENIED'].includes(state??'')))clear()
    return response
  }
  if(!previous) {
    const attemptSignal=AbortSignal.any([request.signal,AbortSignal.timeout(20000)])
    try {
      const response=await send(false,attemptSignal)
      const state=response.headers.get('X-Operation-State')
      if(state==='COMPLETE'||state==='UNKNOWN'||state==='CONFLICT'||(response.status>=400&&response.status<500))return finish(response)
      // Compatibility with endpoints not yet supporting the ledger. Never retry
      // a successful legacy response; ambiguous results must use status only.
      if(response.ok&&state!=='PENDING'){clear();return response}
      await response.body?.cancel()
    } catch(error) {
      request.signal.throwIfAborted()
      if(!(error instanceof TypeError)&&!(error instanceof DOMException&&error.name==='TimeoutError')&&!(attemptSignal.aborted&&attemptSignal.reason?.name==='TimeoutError')&&!(error instanceof HttpFailure&&[408,429,500,502,503,504].includes(error.status)))throw error
    }
  }
  const done=markRecovering()
  try {
    const response=await recoverRead(async signal=>{
      let result=await send(true,signal)
      if(result.headers.get('X-Operation-State')==='ABSENT'){
        await result.body?.cancel()
        // Same durable key; a racing original request cannot execute twice.
        result=await send(false,signal)
      }
      if(result.headers.get('X-Operation-State')==='PENDING') {
        await result.body?.cancel()
        return new Response(null,{status:503,headers:{'Retry-After':'2'}})
      }
      return result
    },request.signal)
    return finish(response)
  } finally {done()}
}
