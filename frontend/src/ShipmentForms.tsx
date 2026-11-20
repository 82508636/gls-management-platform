import { useEffect, useRef, useState, useId, type ReactNode, type FormEvent } from 'react'
import { apiUrl } from './api'
import type { AuthSession } from './auth'

export type CustomerOption={id:string;customerCode:string;shippingName:string;active?:boolean;address?:string;postalCode?:string;locality?:string;country?:string;contactName?:string;phone?:string;mobile?:string}
type Plan={id:string;designation:string;version:number;validFrom:string;validTo:string|null;routes:{code:string;designation:string;country:string}[]}
export const today=()=>new Date().toLocaleDateString('sv-SE')
export async function requestJson<T>(auth:AuthSession,path:string,init?:RequestInit):Promise<T>{
  const response=await auth.fetch(apiUrl+path,init)
  if(!response.ok){
    const message=response.status===409?'O registo foi alterado ou finalizado. Atualize a lista.':response.status===403?'Sem permissão para esta operação.':response.status>=500?'Não foi possível confirmar a operação. Consulte a lista antes de repetir.':'Não foi possível validar os dados. Confirme os campos e a configuração de preços.'
    throw Object.assign(new Error(message),{uncertain:response.status>=500})
  }
  return response.json()
}
export function EditorDialog({title,onClose,children,dirty=false,busy=false}:{title:string;onClose:()=>void;children:ReactNode;dirty?:boolean;busy?:boolean}){
  const ref=useRef<HTMLDialogElement>(null)
  useEffect(()=>{const dialog=ref.current;dialog?.showModal();return()=>dialog?.close()},[])
  useEffect(()=>{
    const warn=(event:BeforeUnloadEvent)=>{if(dirty||busy){event.preventDefault();event.returnValue=''}}
    window.addEventListener('beforeunload',warn);return()=>window.removeEventListener('beforeunload',warn)
  },[dirty,busy])
  function close(){if(!busy&&(!dirty||window.confirm('Descartar as alterações não guardadas?')))onClose()}
  return <dialog ref={ref} className="shipment-editor" aria-label={title} onCancel={e=>{e.preventDefault();close()}}>
    <div className="shipment-editor-heading"><h2>{title}</h2><button type="button" className="secondary" disabled={busy} onClick={close}>Fechar</button></div>{children}
  </dialog>
}
export function CustomerPicker({auth,value,onChange}:{auth:AuthSession;value:CustomerOption|null;onChange:(value:CustomerOption|null)=>void}){
  const listId=useId()
  const [query,setQuery]=useState(''),[rows,setRows]=useState<CustomerOption[]>([]),[error,setError]=useState(''),[loading,setLoading]=useState(false)
  const [open,setOpen]=useState(false),[active,setActive]=useState(-1)
  useEffect(()=>{if(value)setQuery(value.customerCode+' — '+value.shippingName)},[value])
  useEffect(()=>{
    if(value||!query.trim()){setRows([]);setLoading(false);setError('');return}
    const controller=new AbortController();setLoading(true);setError('');setRows([]);setActive(-1)
    const timer=setTimeout(()=>void requestJson<{content:CustomerOption[]}>(auth,'/customers?size=20&query='+encodeURIComponent(query.trim()),{signal:controller.signal})
      .then(result=>{if(!controller.signal.aborted)setRows(result.content)})
      .catch(()=>{if(!controller.signal.aborted)setError('Não foi possível pesquisar clientes.')})
      .finally(()=>{if(!controller.signal.aborted)setLoading(false)}),200)
    return()=>{clearTimeout(timer);controller.abort()}
  },[query,auth,value])
  function choose(row:CustomerOption){if(row.active===false)return;onChange(row);setQuery(row.customerCode+' — '+row.shippingName);setOpen(false);setActive(-1)}
  const visible=open&&!value&&!!query.trim()
  return <section className="shipment-customer-picker" onBlur={event=>{if(!event.currentTarget.contains(event.relatedTarget as Node|null))setOpen(false)}}>
    <label>Cliente<input aria-label="Pesquisar cliente" role="combobox" aria-autocomplete="list" aria-expanded={visible} aria-controls={listId} aria-activedescendant={visible&&active>=0?listId+'-'+active:undefined}
      autoComplete="off" type="text" maxLength={200} value={query} onFocus={()=>setOpen(true)}
      onChange={e=>{setQuery(e.target.value);onChange(null);setRows([]);setLoading(!!e.target.value.trim());setActive(-1);setOpen(true)}}
      onKeyDown={e=>{
        if(e.key==='Escape'&&open){e.preventDefault();e.stopPropagation();setOpen(false)}
        if(e.key==='ArrowDown'||e.key==='ArrowUp'){e.preventDefault();setOpen(true);setActive(i=>rows.length?(e.key==='ArrowDown'?Math.min(i+1,rows.length-1):Math.max(i-1,0)):-1)}
        if(e.key==='Enter'&&visible){e.preventDefault();if(active>=0&&rows[active])choose(rows[active])}
      }} placeholder="Código, nome ou NIF"/>
    </label>
    {auth.roles.some(role=>['ADMIN','OPERATOR','FRONT_DESK'].includes(role))&&<button type="button" className="customer-create-button" data-ui-action="create" aria-label="Criar cliente (abre numa nova aba)" title="Criar cliente numa nova aba" onClick={()=>window.open('/clientes?criar=1','_blank','noopener,noreferrer')}>+</button>}
    {visible&&<div className="customer-suggestions">
      {loading&&<p role="status">A pesquisar…</p>}{error&&<p role="alert">{error}</p>}
      <ul id={listId} role="listbox" aria-label="Resultados de clientes">{rows.map((row,index)=><li key={row.id} id={listId+'-'+index} role="option" aria-selected={active===index} aria-disabled={row.active===false}
        onMouseDown={e=>e.preventDefault()} onMouseEnter={()=>setActive(index)} onClick={()=>choose(row)}><span>{row.customerCode}</span> {row.shippingName}{row.active===false&&<small> — Inativo: ative o cliente na ficha para criar envios.</small>}</li>)}</ul>
      {!loading&&!error&&!rows.length&&<p role="status">Não foram encontrados clientes.</p>}
      {rows.length===20&&<p>Primeiros 20 resultados. Continue a escrever para refinar.</p>}
    </div>}
  </section>
}
export function ShipmentCreate({auth,onClose,onSaved}:{auth:AuthSession;onClose:()=>void;onSaved:()=>void}){
  const [customer,setCustomer]=useState<CustomerOption|null>(null),[plans,setPlans]=useState<Plan[]>([])
  const [planId,setPlanId]=useState(''),[routeCode,setRouteCode]=useState(''),[day,setDay]=useState(today)
  const [error,setError]=useState(''),[loading,setLoading]=useState(true),[saving,setSaving]=useState(false),[uncertain,setUncertain]=useState(false),[dirty,setDirty]=useState(false)
  const busy=useRef(false)
  useEffect(()=>{const controller=new AbortController();setLoading(true);void requestJson<Plan[]>(auth,'/pricing/shipment-options?shipmentDate='+encodeURIComponent(day),{signal:controller.signal})
    .then(data=>{if(!controller.signal.aborted)setPlans(data)}).catch(()=>{if(!controller.signal.aborted)setError('Não foi possível carregar as tabelas de preços.')}).finally(()=>{if(!controller.signal.aborted)setLoading(false)})
    return()=>controller.abort()},[auth,day])
  const available=plans.filter(p=>p.validFrom<=day&&(!p.validTo||p.validTo>=day)),plan=available.find(p=>p.id===planId),route=plan?.routes.find(r=>r.code===routeCode)
  async function save(event:FormEvent<HTMLFormElement>){
    event.preventDefault();if(busy.current||uncertain)return
    if(!customer||!plan||!route){setError('Selecione um cliente, tabela de preços e rota válidos.');return}
    const values=new FormData(event.currentTarget),text=(key:string)=>String(values.get(key)??'').trim()
    const dimensions=['lengthCm','widthCm','heightCm'].map(key=>text(key)?Number(text(key)):null)
    if(dimensions.some(v=>v!==null)&&dimensions.some(v=>v===null)){setError('Preencha as três dimensões ou deixe todas em branco.');return}
    const payload={customerId:customer.id,pricingPlanId:plan.id,routeCode:route.code,shipmentDate:day,dueDate:text('dueDate')||null,parcelCount:Number(text('parcelCount')),actualWeightKg:Number(text('actualWeightKg')),lengthCm:dimensions[0],widthCm:dimensions[1],heightCm:dimensions[2],paymentStatus:text('paymentStatus'),
      recipient:{designation:text('designation'),contactName:text('contactName'),address:text('address'),postalCode:text('postalCode'),locality:text('locality'),country:route.country,email:text('email'),phone:text('phone'),mobile:text('mobile')}}
    busy.current=true;setSaving(true);setError('')
    try{await requestJson(auth,'/shipments',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify(payload)});onSaved()}
    catch(e){setError((e as Error).message);setUncertain(!(e instanceof Error)||!('uncertain' in e)||Boolean((e as {uncertain?:boolean}).uncertain))}
    finally{busy.current=false;setSaving(false)}
  }
  return <EditorDialog title="Novo envio" onClose={onClose} dirty={dirty} busy={saving}>
    <form className="shipment-create-form" onSubmit={save} onChange={()=>setDirty(true)}><fieldset disabled={saving||uncertain}>
      <CustomerPicker auth={auth} value={customer} onChange={value=>{setCustomer(value);setDirty(true)}}/>
      <div className="shipment-form-grid">
        <label>Data de envio *<input aria-label="Data de envio" type="date" required value={day} onChange={e=>{setDay(e.target.value);setPlanId('');setRouteCode('')}}/></label>
        <label>Tabela de preços *<select aria-label="Tabela de preços" required value={planId} onChange={e=>{setPlanId(e.target.value);setRouteCode('')}}><option value="">Selecionar…</option>{available.map(p=><option key={p.id} value={p.id}>{p.designation} · v{p.version}</option>)}</select></label>
        <label>Rota *<select aria-label="Rota" required value={routeCode} onChange={e=>setRouteCode(e.target.value)}><option value="">Selecionar…</option>{plan?.routes.map(r=><option key={r.code} value={r.code}>{r.designation} ({r.country})</option>)}</select></label>
      </div>
      {loading?<p>A carregar preços…</p>:!available.length&&<p role="status">Não há tabelas ativas para esta data. Configure e ative uma tabela de preços antes de criar envios.</p>}
      <h3>Destinatário</h3><div className="shipment-form-grid">
        <label>Designação *<input aria-label="Designação do destinatário" name="designation" required maxLength={200}/></label>
        <label>Contacto<input name="contactName" maxLength={200}/></label><label>País<input aria-label="País de destino" readOnly value={route?.country??''}/></label>
        <label className="shipment-field-wide">Morada *<input aria-label="Morada do destinatário" name="address" required maxLength={500}/></label>
        <label>Código postal *<input name="postalCode" required maxLength={20}/></label><label>Localidade *<input name="locality" required maxLength={120}/></label>
        <label>E-mail<input name="email" type="email" maxLength={254}/></label><label>Telefone<input name="phone" maxLength={50}/></label><label>Telemóvel<input name="mobile" maxLength={50}/></label>
      </div>
      <h3>Remessa</h3><div className="shipment-form-grid">
        <label>Volumes *<input aria-label="Volumes" name="parcelCount" type="number" min={1} max={10000} step={1} defaultValue={1} required/></label>
        <label>Peso total (kg) *<input aria-label="Peso total (kg)" name="actualWeightKg" type="number" min="0.001" step="0.001" required/></label>
        {['Comprimento (cm)','Largura (cm)','Altura (cm)'].map((label,i)=><label key={label}>{label}<input name={['lengthCm','widthCm','heightCm'][i]} type="number" min="0.01" step="0.01"/></label>)}
        <label>Vencimento<input name="dueDate" type="date" min={day}/></label>
        <label>Pagamento<select aria-label="Pagamento" name="paymentStatus"><option value="PENDING">Por pagar</option><option value="PAID">Pago</option></select></label>
      </div>
      <p className="shipments-note">O valor é calculado pelo servidor com a tabela selecionada. A criação regista um envio local; não emite etiquetas nem comunica com a GLS.</p>
      </fieldset>{error&&<p role="alert" className="error">{error}</p>}
      <footer><button data-ui-action="create" disabled={saving||uncertain||loading||!customer||!route}>{saving?'A guardar…':'Criar envio'}</button></footer>
    </form>
  </EditorDialog>
}
