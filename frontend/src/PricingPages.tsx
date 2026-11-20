import {useScopedAuth,useLatestRead} from './useScopedAuth'
import { FormEvent, useEffect, useRef, useState } from 'react'
import type { AuthSession } from './auth'
import { apiUrl } from './api'
import { ContextualPageHeading } from './ContextualPageHeading'
import { EditorDialog, today } from './ShipmentForms'
import { ServicePriceGrid } from './ServicePriceGrid'
import { PlanFee } from './PlanFee'
import {EntityHistory} from './EntityHistory'
import './shipments.css'
import './pricing-accordion.css'
type PlanStatus='DRAFT'|'ACTIVE'|'ARCHIVED'
type PlanSummary={id:string;code:string;designation:string;version:number;validFrom:string;validTo:string|null;currency:string;fuelSurchargePercent:number;vatPercent:number;status:PlanStatus}
type PlanDetail=PlanSummary
export function PricingPlansPage({auth:sourceAuth}:{auth:AuthSession}){
  const auth=useScopedAuth(sourceAuth)
 const [plans,setPlans]=useState<PlanSummary[]>([]),[id,setId]=useState(''),[error,setError]=useState(''),[loading,setLoading]=useState(true),[creating,setCreating]=useState(false)
 const [historyId,setHistoryId]=useState<string|null>(null)
 const admin=auth.roles.includes('ADMIN'),selected=plans.find(p=>p.id===id)
 const beginRead=useLatestRead()
 async function load(preferred?:string){const signal=beginRead();setLoading(true);try{const response=await auth.fetch(apiUrl+'/pricing/plans',{signal});if(!response.ok)throw Error();const rows=await response.json() as PlanSummary[];if(signal.aborted)return;setPlans(rows);setId(current=>preferred??(rows.some(p=>p.id===current)?current:rows[0]?.id??''));setError('')}catch{if(!signal.aborted)setError('Não foi possível carregar as tabelas.')}finally{if(!signal.aborted)setLoading(false)}}
 useEffect(()=>{void load()},[])
 return <main className="workspace-page pricing-page"><ContextualPageHeading title="Tabelas de preços" trail={['Configuração comercial','Preços por serviço']}/>
 {creating&&<NewPricingPlan auth={auth} onClose={()=>setCreating(false)} onSaved={saved=>{setCreating(false);void load(saved)}}/>}
 {historyId&&<EditorDialog title="Histórico da tabela de preços" onClose={()=>setHistoryId(null)}><EntityHistory auth={auth} path={`/pricing/plans/${historyId}/history`}/></EditorDialog>}
 {error&&<p role="alert">{error}</p>}
 <section className="pricing-layout"><aside className="panel pricing-plan-list"><div className="pricing-list-head"><h2>Tabelas</h2>{admin&&<button data-ui-action="create" onClick={()=>setCreating(true)}>+ Nova tabela</button>}</div>
 {loading&&<p role="status">{plans.length?'A atualizar…':'A carregar…'}</p>}{plans.map(plan=><button key={plan.id} className={id===plan.id?'is-selected':''} onClick={()=>setId(plan.id)}><strong>{plan.designation}</strong><span>{plan.code} · v{plan.version}</span><small>{statusLabel(plan.status)}</small></button>)}</aside>
 {selected&&<div className="pricing-main">
 {admin&&<button type="button" className="secondary" onClick={()=>setHistoryId(selected.id)}>Histórico de alterações</button>}
 <PlanFee key={'fee-'+selected.id} auth={auth} planId={selected.id} editable={admin&&selected.status!=='ARCHIVED'}/>
 <section className="panel pricing-editor"><ServicePriceGrid key={selected.id} auth={auth} planId={selected.id} currency={selected.currency} editable={admin&&selected.status!=='ARCHIVED'}/></section></div>}
 </section></main>
}
function NewPricingPlan({auth,onClose,onSaved}:{auth:AuthSession;onClose:()=>void;onSaved:(id:string)=>void}){
  const [saving,setSaving]=useState(false),[dirty,setDirty]=useState(false),[error,setError]=useState(''),[uncertain,setUncertain]=useState(false)
  const busy=useRef(false)
  async function save(event:FormEvent<HTMLFormElement>){
    event.preventDefault();if(busy.current||uncertain)return
    const data=new FormData(event.currentTarget),text=(key:string)=>String(data.get(key)??'').trim()
    if(!text('code')||!text('designation')){setError('Preencha o código e a designação.');return}
    if(text('validTo')&&text('validTo')<text('validFrom')){setError('A data final não pode ser anterior à data inicial.');return}
    busy.current=true;setSaving(true);setError('')
    try{
      const response=await auth.fetch(`${apiUrl}/pricing/plans`,{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify({code:text('code'),designation:text('designation'),version:Number(text('version')),validFrom:text('validFrom'),validTo:text('validTo')||null,currency:text('currency').toUpperCase(),fuelSurchargePercent:Number(text('fuelSurchargePercent')),vatPercent:Number(text('vatPercent'))})})
      if(!response.ok){if(response.status>=500)setUncertain(true);setError(response.status===409?'Já existe uma tabela com este código e versão.':response.status===403?'Não tem permissão para criar tabelas.':response.status>=500?'Não foi possível confirmar a criação. Feche e atualize a lista antes de repetir.':'Não foi possível criar a tabela. Confirme os dados indicados.');return}
      const saved=await response.json() as PlanDetail;onSaved(saved.id)
    }catch{setUncertain(true);setError('Não foi possível confirmar a criação. Feche e atualize a lista antes de repetir.')}
    finally{busy.current=false;setSaving(false)}
  }
  return <EditorDialog title="Nova tabela de preços" onClose={onClose} dirty={dirty} busy={saving}><form className="shipment-create-form" onSubmit={save} onChange={()=>setDirty(true)}>
    <fieldset disabled={saving||uncertain}><div className="shipment-form-grid">
      <label>Código *<input name="code" required maxLength={40}/></label><label>Designação *<input name="designation" required maxLength={160}/></label>
      <label>Versão *<input name="version" type="number" required min={1} max={2147483647} step={1} defaultValue={1}/></label>
      <label>Válida desde *<input name="validFrom" type="date" required defaultValue={today()}/></label><label>Válida até<input name="validTo" type="date"/></label>
      <label>Moeda *<input name="currency" required pattern="[A-Za-z]{3}" maxLength={3} defaultValue="EUR"/></label>
      <label>IVA (%) *<input name="vatPercent" type="number" required min={0} max={100} step="0.01"/></label>
    </div></fieldset><p className="shipments-note">Guarde os pesos e preços na grelha. Os preços guardados ficam disponíveis durante a validade da tabela, sem ativação. Células vazias permanecem sem preço configurado. Os serviços são geridos na página Serviços.</p>
    {error&&<p role="alert" className="error">{error}</p>}<footer><button type="submit" data-ui-action="create" disabled={saving||uncertain}>{saving?'A criar…':'Criar tabela'}</button></footer>
  </form></EditorDialog>
}
function statusLabel(value:PlanStatus){return value==='ARCHIVED'?'Arquivada':'Guardada'}
