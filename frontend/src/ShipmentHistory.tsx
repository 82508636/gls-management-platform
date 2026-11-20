import {useEffect,useState} from 'react'
import type {AuthSession} from './auth'
import {requestJson} from './ShipmentForms'
import {ShipmentOperationalDetails} from './ShipmentOperationalDetails'
type Snapshot={formDetails?:unknown;total:number;currency:string;actualWeightKg:number;parcelCount:number;routeDesignation:string;recipientAddress:string;recipientPostalCode:string;recipientCountry:string}
type Entry={revision:number;changedAt:string;changedBy:string;before:Snapshot;after:Snapshot}
export function ShipmentHistory({auth,id}:{auth:AuthSession;id:string}){
  const [rows,setRows]=useState<Entry[]|null>(null),[error,setError]=useState('')
  useEffect(()=>{const controller=new AbortController();void requestJson<Entry[]>(auth,`/shipments/${id}/history`,{signal:controller.signal}).then(setRows).catch(e=>{if(!controller.signal.aborted)setError(e.message)});return()=>controller.abort()},[auth,id])
  return <section aria-label="Histórico de alterações"><h3>Histórico de alterações</h3>{error&&<p role="alert">{error}</p>}{!rows&&!error&&<p>A carregar histórico…</p>}{rows?.length===0&&<p>Sem alterações registadas.</p>}
    {rows?.map(row=><details key={row.revision}><summary>Versão {row.revision} · {new Date(row.changedAt).toLocaleString('pt-PT')} · {row.changedBy}</summary>
      {(['before','after'] as const).map((key,i)=><section key={key}><h4>{i?'Depois':'Antes'}</h4><p>{row[key].routeDesignation} · {row[key].parcelCount} volumes · {row[key].actualWeightKg} kg · Total {row[key].total} {row[key].currency}</p><p>{row[key].recipientAddress} · {row[key].recipientPostalCode} · {row[key].recipientCountry}</p><ShipmentOperationalDetails value={row[key].formDetails}/></section>)}
    </details>)}
  </section>
}
