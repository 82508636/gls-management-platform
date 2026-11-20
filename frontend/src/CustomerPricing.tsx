import {useEffect,useState,useRef} from 'react'
import {ServicePriceGrid,type Grid,type Saved} from './ServicePriceGrid'
import type {AuthSession} from './auth'
import {apiUrl} from './api'
import {EntityHistory} from './EntityHistory'
import './customer-pricing.css'
export type AssignedTable={planId:string|null;revision:number;code:string|null;designation:string|null;version:number|null}
export async function pricingJson<T>(auth:AuthSession,path:string,init?:RequestInit):Promise<T>{
 const response=await auth.fetch(apiUrl+'/pricing'+path,init)
 if(!response.ok){
  const body=await response.json().catch(()=>null)
  throw new Error(response.status>=500?'Não foi possível consultar a configuração de preços.':body?.message||'Não foi possível validar a tabela e os preços.')
 }
 return response.json()
}
export function CustomerPricing({auth,customerId}:{auth:AuthSession;customerId:string}){
 const [tab,setTab]=useState<'prices'|'fees'>('prices')
 const [assignment,setAssignment]=useState<AssignedTable|null>(null),[plans,setPlans]=useState<{id:string;code:string;designation:string;version:number;status:string;ownerCustomerId?:string|null}[]>([])
 const [selected,setSelected]=useState(''),[error,setError]=useState(''),[notice,setNotice]=useState(''),[busy,setBusy]=useState(false)
 const admin=auth.roles.includes('ADMIN')
 const [editorPlan,setEditorPlan]=useState<string|null>(null),[showHistory,setShowHistory]=useState(false)
 const [feeLabel,setFeeLabel]=useState('A carregar…')
 const current=useRef<AssignedTable|null>(null),customBusy=useRef(false)
 useEffect(()=>{setEditorPlan(null);setShowHistory(false)},[customerId])
 useEffect(()=>{current.current=assignment},[assignment])
 useEffect(()=>{const controller=new AbortController();setFeeLabel('A carregar…')
  if(!assignment?.planId){setFeeLabel('Sem tabela associada');return()=>controller.abort()}
  const planId=assignment.planId, date=new Date(),today=`${date.getFullYear()}-${String(date.getMonth()+1).padStart(2,'0')}-${String(date.getDate()).padStart(2,'0')}`
  void pricingJson<{feeId:string|null;validFrom:string|null;validTo:string|null}>(auth,`/plans/${planId}/fee`,{signal:controller.signal}).then(async value=>{
   if(!value.feeId||!value.validFrom||today<value.validFrom||(value.validTo&&today>value.validTo))return 'Sem taxa em vigor'
   const response=await auth.fetch(`${apiUrl}/additional-fees/${encodeURIComponent(value.feeId)}`,{signal:controller.signal})
   if(!response.ok)throw new Error('load failed')
   const fee=await response.json() as {configuration:{active:boolean;customerName:string;code:string}}
   return fee.configuration.active ? `${fee.configuration.customerName || fee.configuration.code} · depende do serviço e destino` : 'Sem taxa em vigor'
  }).then(label=>{if(!controller.signal.aborted)setFeeLabel(label)}).catch(()=>{if(!controller.signal.aborted)setFeeLabel('Indisponível')})
  return()=>controller.abort()
 },[auth,assignment?.planId])
 async function customize(groupId:string,grid:Grid):Promise<Saved>{
  if(customBusy.current||!current.current)throw new Error('Aguarde a gravação em curso.')
  customBusy.current=true;setBusy(true)
  try{const result=await pricingJson<{assignment:AssignedTable;saved:Saved}>(auth,`/customers/${customerId}/custom-prices/${encodeURIComponent(groupId)}`,{method:'PUT',headers:{'Content-Type':'application/json'},body:JSON.stringify({planId:current.current.planId,assignmentRevision:current.current.revision,grid})});current.current=result.assignment;setAssignment(result.assignment);setSelected(result.assignment.planId??'');setNotice('Tabela personalizada associada ao cliente. A tabela original não foi alterada.');return result.saved}
  finally{customBusy.current=false;setBusy(false)}
 }
 useEffect(()=>{const controller=new AbortController();setAssignment(null);setError('');setNotice('')
  void Promise.all([pricingJson<AssignedTable>(auth,`/customers/${customerId}/plan`,{signal:controller.signal}),admin?pricingJson<typeof plans>(auth,'/plans',{signal:controller.signal}):Promise.resolve([])])
   .then(([value,rows])=>{if(!controller.signal.aborted){setAssignment(value);setSelected(value.planId??'');setPlans(rows.filter(p=>!p.ownerCustomerId||p.ownerCustomerId===customerId))}})
   .catch(e=>{if(!controller.signal.aborted)setError(e.message)})
  return()=>controller.abort()
 },[auth,customerId,admin])
 async function save(){if(busy||!assignment)return;setBusy(true);setError('');setNotice('')
  try{const value=await pricingJson<AssignedTable>(auth,`/customers/${customerId}/plan`,{method:'PUT',headers:{'Content-Type':'application/json'},body:JSON.stringify({planId:selected||null,revision:assignment.revision})});setAssignment(value);setNotice('Tabela do cliente guardada.')}
  catch(e){setError((e as Error).message)}finally{setBusy(false)}
 }
 return <section className="customer-pricing" aria-label="Preços e taxas do cliente"><div className="customer-pricing-tabs" role="tablist" aria-label="Preços e taxas"><button type="button" role="tab" aria-selected={tab==='prices'} onClick={()=>setTab('prices')}>Tabela de preços</button><button type="button" role="tab" aria-selected={tab==='fees'} onClick={()=>setTab('fees')}>Taxas</button></div><div hidden={tab!=='prices'}>
  {!assignment&&!error&&<p role="status">A carregar tabela do cliente…</p>}
  {assignment&&<><div className="customer-pricing-toolbar">{admin?<label>Tabela atribuída<select value={selected} disabled={busy||!!editorPlan} onChange={e=>setSelected(e.target.value)}><option value="">Sem tabela</option>{assignment.planId&&!plans.some(p=>p.id===assignment.planId)&&<option value={assignment.planId}>{assignment.code} — {assignment.designation}</option>}{plans.map(p=><option key={p.id} value={p.id} disabled={p.status==='ARCHIVED'}>{p.code} — {p.designation} · v{p.version}{p.status==='ARCHIVED'?' (arquivada)':''}</option>)}</select></label>:<div><small>Tabela atribuída</small><p>{assignment.planId?`${assignment.code} — ${assignment.designation} · v${assignment.version}`:'Sem tabela associada'}</p></div>}
   {admin&&selected!==(assignment.planId??'')&&<button type="button" disabled={busy||!!editorPlan} onClick={()=>void save()}>{busy?'A guardar…':'Guardar tabela'}</button>}
   {admin&&assignment.planId&&!editorPlan&&<button type="button" disabled={busy||selected!==assignment.planId} onClick={()=>setEditorPlan(assignment.planId)}>Personalizar tabela</button>}</div>
   <div className="customer-pricing-status"><span>{assignment.planId?(plans.find(p=>p.id===assignment.planId)?.ownerCustomerId===customerId?'Tabela personalizada':'Tabela atribuída'):'Sem tabela associada'}</span><span>Taxa em vigor: <strong>{feeLabel}</strong></span></div>
   {editorPlan&&<p className="customer-pricing-hint">Altere os preços e grave cada grupo. A primeira gravação cria uma tabela exclusiva para este cliente, preservando os valores restantes.</p>}
   {assignment.planId&&<><h3>Preços por serviço</h3><ServicePriceGrid key={editorPlan||assignment.planId} auth={auth} planId={editorPlan||assignment.planId} currency="EUR" editable={!!editorPlan&&!busy} saveGroup={editorPlan?customize:undefined}/></>}
   {admin&&assignment.planId&&<div className="customer-pricing-history"><button type="button" className="secondary" onClick={()=>setShowHistory(value=>!value)}>{showHistory?'Ocultar histórico':'Consultar histórico de preços'}</button>{showHistory&&<EntityHistory auth={auth} path={`/pricing/plans/${assignment.planId}/history`}/>}</div>}</>}
  {error&&<p role="alert">{error}</p>}{notice&&<p role="status">{notice}</p>}</div>{tab==='fees'&&<CustomerFeeList auth={auth} customerId={customerId} admin={admin}/>}
 </section>
}

type FeeRuleKey={serviceId:string|null;supplier:string|null;supplierId:string|null;billingZoneId:string|null}
type CustomerFee={id:string;version:number;configuration:{code:string;customerName:string;active:boolean;priceRules:(FeeRuleKey&{price:number|null;priceUnit:string;calculation:string;every:number})[]}}
type FeeSnapshot={feeId:string;feeVersion:number;revision:number;entries:{key:FeeRuleKey;price:number}[];updatedBy:string|null;updatedAt:string|null}
const ruleKey=(r:FeeRuleKey):FeeRuleKey=>({serviceId:r.serviceId??null,supplier:r.supplier??null,supplierId:r.supplierId??null,billingZoneId:r.billingZoneId??null})
const keyString=(r:FeeRuleKey)=>JSON.stringify(ruleKey(r))
function CustomerFeeList({auth,customerId,admin}:{auth:AuthSession;customerId:string;admin:boolean}){
 const [fees,setFees]=useState<CustomerFee[]>([]),[error,setError]=useState(''),[loading,setLoading]=useState(true),[editing,setEditing]=useState<CustomerFee|null>(null),[snapshot,setSnapshot]=useState<FeeSnapshot|null>(null),[values,setValues]=useState<Record<string,string>>({}),[busy,setBusy]=useState(false),[notice,setNotice]=useState('')
 useEffect(()=>{const c=new AbortController();void auth.fetch(`${apiUrl}/additional-fees`,{signal:c.signal}).then(r=>{if(!r.ok)throw Error();return r.json() as Promise<CustomerFee[]>}).then(rows=>{if(!c.signal.aborted)setFees(rows)}).catch(()=>{if(!c.signal.aborted)setError('Não foi possível carregar as taxas.')}).finally(()=>{if(!c.signal.aborted)setLoading(false)});return()=>c.abort()},[auth])
 async function open(fee:CustomerFee){if(busy)return;setBusy(true);setError('');setNotice('');try{const data=await pricingJson<FeeSnapshot>(auth,`/customers/${customerId}/fees/${fee.id}`);setEditing(fee);setSnapshot(data);setValues(Object.fromEntries(data.entries.map(entry=>[keyString(entry.key),String(entry.price)])))}catch(e){setError((e as Error).message)}finally{setBusy(false)}}
 async function save(){if(!editing||!snapshot||busy)return;setBusy(true);setError('');setNotice('');try{const entries=editing.configuration.priceRules.filter(rule=>(values[keyString(rule)]??'').trim()!=='').map(rule=>({key:ruleKey(rule),price:Number(values[keyString(rule)])}));if(entries.some(entry=>!Number.isFinite(entry.price)||entry.price<0))throw Error('Indique valores personalizados válidos e não negativos.');const result=await pricingJson<FeeSnapshot>(auth,`/customers/${customerId}/fees/${editing.id}`,{method:'PUT',headers:{'Content-Type':'application/json'},body:JSON.stringify({revision:snapshot.revision,feeVersion:editing.version,entries})});setSnapshot(result);setNotice('Valores personalizados guardados para este cliente.')}catch(e){setError((e as Error).message)}finally{setBusy(false)}}
 return <div><h3>Taxas existentes</h3>{loading&&<p role="status">A carregar taxas…</p>}{error&&<p role="alert">{error}</p>}{notice&&<p role="status">{notice}</p>}<div className="table-wrap"><table><thead><tr><th>Código</th><th>Designação</th><th>Estado</th><th>Valores gerais</th><th>Ações</th></tr></thead><tbody>{fees.map(fee=><tr key={fee.id}><td>{fee.configuration.code}</td><td>{fee.configuration.customerName}</td><td>{fee.configuration.active?'Ativa':'Inativa'}</td><td>{fee.configuration.priceRules.map((rule,i)=><div key={i}>{rule.price===null?'Não configurado':`${rule.price} ${rule.priceUnit==='PERCENT'?'%':'€'}`} · {rule.calculation}</div>)}</td><td><button type="button" className="secondary" disabled={busy} onClick={()=>void open(fee)}>{admin?'Personalizar':'Consultar'}</button></td></tr>)}</tbody></table></div>{editing&&snapshot&&<section className="customer-fee-editor"><h3>{editing.configuration.customerName}</h3>{snapshot.feeVersion!==0&&snapshot.feeVersion!==editing.version&&<p role="alert">A taxa geral foi alterada. Reveja as regras e grave novamente os valores personalizados.</p>}<p className="customer-pricing-hint">Deixe o valor vazio para usar o valor geral. A taxa só é aplicada quando estiver associada e as suas condições forem cumpridas.</p><div className="table-wrap"><table><thead><tr><th>Serviço</th><th>Fornecedor</th><th>Zona</th><th>Unidade</th><th>Valor geral</th><th>Valor para este cliente</th></tr></thead><tbody>{editing.configuration.priceRules.map((rule,i)=><tr key={i}><td>{rule.serviceId||'Todos'}</td><td>{rule.supplierId||rule.supplier||'Todos'}</td><td>{rule.billingZoneId||'Todas'}</td><td>{rule.calculation} / {rule.every} · {rule.priceUnit==='PERCENT'?'%':'€'}</td><td>{rule.price??'Não configurado'}</td><td><input aria-label={`Valor personalizado regra ${i+1}`} type="number" min="0" max="99999999" step="0.0001" disabled={!admin||busy} value={values[keyString(rule)]??''} onChange={e=>setValues({...values,[keyString(rule)]:e.target.value})}/></td></tr>)}</tbody></table></div>{snapshot.updatedAt&&<p className="customer-pricing-hint">Última alteração: {new Date(snapshot.updatedAt).toLocaleString('pt-PT')} · {snapshot.updatedBy}</p>}{admin&&<button type="button" disabled={busy} onClick={()=>void save()}>{busy?'A guardar…':'Gravar valores'}</button>} <button type="button" className="secondary" disabled={busy} onClick={()=>setEditing(null)}>Fechar</button></section>}</div>
}
