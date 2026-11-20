import {useEffect,useState} from 'react'
import type {AuthSession} from './auth'
import {apiUrl} from './api'
import {today} from './ShipmentForms'
type Assignment={feeId:string|null;validFrom:string|null;validTo:string|null;revision:number}
type Fee={id:string;configuration:{code:string;customerName:string;active:boolean}}
export function PlanFee({auth,planId,editable}:{auth:AuthSession;planId:string;editable:boolean}){
 const [value,setValue]=useState<Assignment>({feeId:null,validFrom:today(),validTo:null,revision:0}),[fees,setFees]=useState<Fee[]>([]),[error,setError]=useState(''),[ready,setReady]=useState(false),[saving,setSaving]=useState(false),[saved,setSaved]=useState(false)
 async function json<T>(path:string,init?:RequestInit):Promise<T>{const r=await auth.fetch(apiUrl+path,init);if(!r.ok){const body=await r.json().catch(()=>({}));throw Error(body.message??'Não foi possível obter/guardar a associação da taxa.')}return r.json()}
 useEffect(()=>{const c=new AbortController();void Promise.all([json<Assignment>(`/pricing/plans/${planId}/fee`,{signal:c.signal}),json<Fee[]>('/additional-fees',{signal:c.signal})]).then(([a,f])=>{if(!c.signal.aborted){setValue({...a,validFrom:a.validFrom??today()});setFees(f);setReady(true)}}).catch(e=>{if(!c.signal.aborted)setError(e.message)});return()=>c.abort()},[auth,planId])
 async function save(){if(saving)return;setSaving(true);setError('');try{setValue(await json<Assignment>(`/pricing/plans/${planId}/fee`,{method:'PUT',headers:{'Content-Type':'application/json'},body:JSON.stringify(value)}));setSaved(true)}catch(e){setError((e as Error).message)}finally{setSaving(false)}}
 return <details className="panel"><summary>Taxa adicional automática</summary><p>A taxa ativa é aplicada automaticamente dentro deste período, sem alterar os preços da tabela.</p><fieldset disabled={!editable||!ready||saving} onChange={()=>setSaved(false)}><div className="shipment-form-grid">
 <label>Taxa<select value={value.feeId??''} onChange={e=>setValue({...value,feeId:e.target.value||null})}><option value="">Sem taxa associada</option>{fees.map(f=><option key={f.id} value={f.id}>{f.configuration.code} — {f.configuration.customerName}{f.configuration.active?'':' (inativa)'}</option>)}</select></label>
 <label>Em vigor desde<input type="date" value={value.validFrom??''} onChange={e=>setValue({...value,validFrom:e.target.value})}/></label><label>Até<input type="date" value={value.validTo??''} onChange={e=>setValue({...value,validTo:e.target.value||null})}/></label>
 </div>{editable&&<button type="button" disabled={!value.validFrom} onClick={()=>void save()}>{saving?'A guardar…':'Guardar associação'}</button>}</fieldset>{error&&<p role="alert">{error}</p>}{saved&&<p role="status">Associação guardada.</p>}</details>
}
