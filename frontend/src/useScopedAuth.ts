import {useCallback,useEffect,useMemo,useRef} from 'react'
import type {AuthSession} from './auth'

export function useLatestRead() {
  const current=useRef<AbortController|null>(null)
  useEffect(()=>()=>current.current?.abort(),[])
  return useCallback(()=>{current.current?.abort();current.current=new AbortController();return current.current.signal},[])
}

/** Read lifetime belongs to its page/modal, not to the application session. */
export function useScopedAuth(source: AuthSession): AuthSession {
  const controllers=useRef(new Set<AbortController>())
  const active=useRef(true)
  useEffect(()=>{
    active.current=true
    return()=>{active.current=false;controllers.current.forEach(controller=>controller.abort());controllers.current.clear()}
  },[source])
  return useMemo(()=>({...source,fetch:async(input:RequestInfo|URL,init:RequestInit={})=>{
    const method=(init.method??(input instanceof Request?input.method:'GET')).toUpperCase()
    if(method!=='GET'&&method!=='HEAD')return source.fetch(input,init)
    const controller=new AbortController();controllers.current.add(controller)
    try {
      // StrictMode replays child effects before the parent's effect setup.
      await Promise.resolve()
      if(!active.current)controller.abort()
      const original=init.signal??(input instanceof Request?input.signal:undefined)
      const signal=AbortSignal.any([controller.signal,...(original?[original]:[])])
      signal.throwIfAborted()
      const result=await source.fetch(input,{...init,signal})
      signal.throwIfAborted()
      return result
    } finally {controllers.current.delete(controller)}
  }}),[source])
}
