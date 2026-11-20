// Only idempotent reads are retried. No response bodies or credentials are cached.
const pending = new Set<symbol>()
const listeners = new Set<() => void>()
export const recoveryCount = () => pending.size
export function subscribeRecovery(listener: () => void) { listeners.add(listener); return () => { listeners.delete(listener) } }
function publish() { listeners.forEach(listener => listener()) }
export function markRecovering() { const id=Symbol();pending.add(id);publish();return()=>{pending.delete(id);publish()} }
let navigation = new AbortController()
export function cancelReads() { navigation.abort(); navigation = new AbortController() }
if (typeof window !== 'undefined') window.addEventListener('popstate', cancelReads)
export class HttpFailure extends Error { constructor(public status: number) { super(`HTTP ${status}`) } }
const transient = (status: number) => [408,429,500,502,503,504].includes(status)
export function wait(ms: number, signal: AbortSignal) {
  return new Promise<void>((resolve,reject) => {
    signal.throwIfAborted()
    const abort = () => { clearTimeout(timer); reject(signal.reason) }
    const timer = setTimeout(() => { signal.removeEventListener('abort',abort); resolve() },ms)
    signal.addEventListener('abort',abort,{once:true})
  })
}
export async function recoverRead(run: (signal: AbortSignal) => Promise<Response>, signal?: AbortSignal, options={fastDelays:[1000,2000,4000],slowDelay:30000,timeout:20000}) {
  const lifetime = AbortSignal.any([navigation.signal,...(signal?[signal]:[])])
  const id=Symbol();let attempt=0
  try {
    for (;;) {
      lifetime.throwIfAborted()
      let retryAfter=0
      const attemptSignal=AbortSignal.any([lifetime,AbortSignal.timeout(options.timeout)])
      try {
        const response=await run(attemptSignal)
        lifetime.throwIfAborted()
        if(!transient(response.status)||['UNKNOWN','COMPLETE'].includes(response.headers.get('X-Operation-State')??'')) {
          // Include body transfer in recovery: a connection can break AFTER headers.
          const body=response.body?await response.arrayBuffer():null
          lifetime.throwIfAborted()
          return new Response(body,{status:response.status,statusText:response.statusText,headers:response.headers})
        }
        const header=response.headers.get('Retry-After')
        if(header)retryAfter=/^\d+$/.test(header)?Number(header)*1000:Math.max(0,Date.parse(header)-Date.now())
        await response.body?.cancel()
      } catch(error) {
        lifetime.throwIfAborted()
        if(!(error instanceof TypeError)&&!(error instanceof DOMException&&error.name==='TimeoutError')&&!(attemptSignal.aborted&&attemptSignal.reason?.name==='TimeoutError')&&!(error instanceof HttpFailure&&transient(error.status)))throw error
      }
      if(!pending.has(id)){pending.add(id);publish()}
      const delay=options.fastDelays[attempt++]??options.slowDelay
      await wait(Math.max(delay,Number.isFinite(retryAfter)?retryAfter:0),lifetime)
    }
  } finally { if(pending.delete(id))publish() }
}
