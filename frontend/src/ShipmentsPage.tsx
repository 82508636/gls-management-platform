import { useEffect, useRef, useState } from 'react'
import type { AuthSession } from './auth'
import { apiUrl } from './api'
import { ContextualPageHeading } from './ContextualPageHeading'
import './shipments.css'
import { ShipmentCreate } from './ShipmentComposer'
import { CollectionRequests } from './CollectionRequests'
import { PickupTasks } from './PickupTasks'
import {ShipmentOperationalDetails} from './ShipmentOperationalDetails'
import {ShipmentHistory} from './ShipmentHistory'
import {ShipmentNotesEdit} from './ShipmentNotesEdit'
import {requestJson} from './ShipmentForms'
import {prepareShipmentEdit,type ShipmentEdit,type SavedShipmentRequest} from './shipmentEdit'

type Shipment = {
  revision:number;editable:boolean;editRequest?:SavedShipmentRequest|null;
  id:string; shipmentNumber:string; externalReference:string; customerId:string;customerCode:string; customerName:string;recipientCode?:string|null;
  recipientDesignation:string; recipientAddress:string; recipientPostalCode:string; recipientLocality:string; recipientCountry:string;
  routeCode:string; routeDesignation:string; shipmentDate:string; dueDate:string; parcelCount:number; actualWeightKg:number; volumetricWeightKg:number; chargeableWeightKg:number;
  total:number; currency:string; shipmentStatus:string; paymentStatus:string; createdAt:string; createdBy:string;
  subtotal?:number;vat?:number;priceBreakdown?:{feeName:string|null;feeCode:string|null;feeAmount:number;feeVersion:number|null}|null;
  totalCosts?:number;gain?:number;costsStatus?:string;
  formDetails?:{driverName?:string|null;vehicleRegistration?:string|null;deliveryNotes?:string|null;internalNotes?:string|null;fields?:{section?:string;label:string;value:string;checked?:boolean}[];deliveryDate?:string|null}|null;
}
type Result = {content:Shipment[]; page:number; totalPages:number; totalElements:number}
const states:Record<string,string>={CREATED:'Criado',IN_TRANSIT:'Em trânsito',DELIVERED:'Entregue',CANCELLED:'Cancelado',INCIDENT:'Incidência'}
const date=(value:string)=>value ? value.split('T')[0].split('-').reverse().join('/') : '—'
const money=(row:Shipment)=>new Intl.NumberFormat('pt-PT',{style:'currency',currency:row.currency}).format(row.total)
const emptyFilters={from:'',to:'',route:'',customer:'',country:'',postalCode:'',createdBy:'',minParcels:'',maxParcels:'',minWeight:'',maxWeight:'',paymentStatus:'',hideFinished:false}

export function ShipmentsPage({auth}:{auth:AuthSession}) {
  const [query,setQuery]=useState(''),[status,setStatus]=useState('')
  const [extra,setExtra]=useState(emptyFilters),[showFilters,setShowFilters]=useState(false),[create,setCreate]=useState(false),[collections,setCollections]=useState(false)
  const [filter,setFilter]=useState({query:'',status:'',page:0,revision:0,...emptyFilters})
  const [data,setData]=useState<Result|null>(null),[loading,setLoading]=useState(true),[error,setError]=useState('')
  const [selected,setSelected]=useState<Shipment|null>(null)
  const [tasks,setTasks]=useState(false)
  const [editing,setEditing]=useState<ShipmentEdit|null>(null),[notes,setNotes]=useState<Shipment|null>(null),[opening,setOpening]=useState(false)
  async function open(id:string,edit=false){
    setOpening(true);setError('')
    try{const current=await requestJson<Shipment>(auth,`/shipments/${id}`);const prepared=prepareShipmentEdit(current);if(edit&&current.editable&&prepared)setEditing(prepared);else setSelected(current)}
    catch(e){setError((e as Error).message)}finally{setOpening(false)}
  }
  function saved(){setEditing(null);setNotes(null);setFilter(f=>({...f,revision:f.revision+1}))}
  function applyFilters(nextStatus=status){
    if((extra.from&&extra.to&&extra.from>extra.to)||(extra.minParcels&&extra.maxParcels&&Number(extra.minParcels)>Number(extra.maxParcels))||(extra.minWeight&&extra.maxWeight&&Number(extra.minWeight)>Number(extra.maxWeight))){setError('O limite mínimo não pode ser superior ao máximo. Verifique as datas, os volumes e o peso.');return}
    setFilter(f=>({...extra,query:query.trim(),status:nextStatus,page:0,revision:f.revision+1}))
  }
  function clearFilters(){setExtra(emptyFilters);setQuery('');setStatus('');setError('');setFilter(f=>({...emptyFilters,query:'',status:'',page:0,revision:f.revision+1}))}
  const detailDialog=useRef<HTMLDialogElement>(null)
  useEffect(()=>{if(selected)detailDialog.current?.showModal()},[selected])
  const allowed=auth.roles.some(role=>['ADMIN','OPERATOR','ACCOUNTING','FRONT_DESK'].includes(role))
  const canWrite=auth.roles.some(role=>['ADMIN','OPERATOR','FRONT_DESK'].includes(role))
  useEffect(()=>{const id=new URLSearchParams(window.location.search).get('envio');if(allowed&&id&&/^[0-9a-f-]{36}$/i.test(id)){window.history.replaceState({},'',window.location.pathname);void open(id)}},[allowed,auth])
  useEffect(()=>{
    if(!allowed||collections)return
    const controller=new AbortController()
    setLoading(true);setError('')
    const params=new URLSearchParams({page:String(filter.page),size:'25',query:filter.query})
    if(filter.status)params.set('status',filter.status)
    for(const key of Object.keys(emptyFilters) as (keyof typeof emptyFilters)[]){
      const value=filter[key];if(value!==''&&value!==false)params.set(key,String(value))
    }
    void auth.fetch(`${apiUrl}/shipments?${params}`,{signal:controller.signal}).then(async response=>{
      if(!response.ok)throw new Error(response.status===403?'Sem permissão para consultar envios.':'Não foi possível carregar os envios.')
      return response.json() as Promise<Result>
    }).then(result=>{if(!controller.signal.aborted)setData(result)})
      .catch(e=>{if(!controller.signal.aborted)setError(e.message)})
      .finally(()=>{if(!controller.signal.aborted)setLoading(false)})
    return ()=>controller.abort()
  },[filter,allowed,auth,collections])
  if(!allowed)return <main><p role="alert">Sem permissão para consultar envios.</p></main>
  if(collections)return <main className="workspace-page shipments-page"><ContextualPageHeading title="Envios e Serviços — Recolhas" trail={[]}/><CollectionRequests auth={auth} onBack={()=>setCollections(false)}/></main>
  return <main className="workspace-page shipments-page">
    <ContextualPageHeading title="Envios e Serviços" trail={[]}/>
    <section className="panel shipments-panel">
      <form className="shipments-toolbar" onSubmit={e=>{e.preventDefault();applyFilters()}}>
        {canWrite&&<button type="button" data-ui-action="create" onClick={()=>setCreate(true)}>+ Novo</button>}
        <button type="button" className="secondary" onClick={()=>setCollections(true)}>Recolhas</button>
        {canWrite&&<button type="button" className="secondary" onClick={()=>setTasks(true)}>Tarefas</button>}
        <button type="button" className="secondary" aria-expanded={showFilters} aria-controls="shipment-filters" onClick={()=>setShowFilters(!showFilters)}>Filtrar {showFilters?'▴':'▾'}</button>
        <button type="button" className="secondary" onClick={()=>setFilter({...filter,revision:filter.revision+1})}>Atualizar</button>
        <button type="button" className="secondary" onClick={clearFilters}>Limpar filtros</button>
        <label>Estado<select aria-label="Estado" value={status} onChange={e=>{setStatus(e.target.value);applyFilters(e.target.value)}}><option value="">Todos</option>{Object.entries(states).map(([key,label])=><option key={key} value={key}>{label}</option>)}</select></label>
        <label className="shipments-search">Pesquisar<input aria-label="Pesquisar envios" type="search" maxLength={200} value={query} onChange={e=>setQuery(e.target.value)} placeholder="N.º envio, cliente, destinatário ou rota"/></label>
        <button type="submit">Pesquisar</button>
        <fieldset id="shipment-filters" className="shipment-filters" hidden={!showFilters}><legend>Filtros de envios</legend>
          <label>Envio desde<input aria-label="Envio desde" type="date" value={extra.from} max={extra.to||undefined} onChange={e=>setExtra({...extra,from:e.target.value})}/></label>
          <label>Envio até<input aria-label="Envio até" type="date" value={extra.to} min={extra.from||undefined} onChange={e=>setExtra({...extra,to:e.target.value})}/></label>
          {(['route','customer','country','postalCode','createdBy'] as const).map((key,i)=><label key={key}>{['Rota','Cliente','País destino (ISO)','CP destino','Criado por'][i]}<input aria-label={['Filtrar rota','Filtrar cliente','Filtrar país destino','Filtrar CP destino','Filtrar criador'][i]} value={extra[key]} maxLength={[60,200,2,20,120][i]} pattern={key==='country'?'[A-Za-z]{2}':undefined} onChange={e=>setExtra({...extra,[key]:e.target.value})}/></label>)}
          <label>Pagamento<select aria-label="Filtrar pagamento" value={extra.paymentStatus} onChange={e=>setExtra({...extra,paymentStatus:e.target.value})}><option value="">Todos</option><option value="PENDING">Por pagar</option><option value="PAID">Pago</option></select></label>
          {(['minParcels','maxParcels','minWeight','maxWeight'] as const).map((key,i)=><label key={key}>{['Volumes mín.','Volumes máx.','Peso mín. (kg)','Peso máx. (kg)'][i]}<input aria-label={['Volumes mínimos','Volumes máximos','Peso mínimo','Peso máximo'][i]} type="number" min={i<2?1:0} step={i<2?1:0.001} value={extra[key]} onChange={e=>setExtra({...extra,[key]:e.target.value})}/></label>)}
          <label className="shipment-filter-check"><input type="checkbox" checked={extra.hideFinished} onChange={e=>setExtra({...extra,hideFinished:e.target.checked})}/>Ocultar finalizados</label>
          <div className="row-actions"><button type="submit">Aplicar filtros</button></div>
        </fieldset>
      </form>
      {tasks&&<PickupTasks auth={auth} onClose={()=>setTasks(false)}/>}
      <p className="shipments-note">Referências locais da plataforma; sem tracking GLS. As datas apresentadas são de envio e vencimento, não de recolha ou entrega.</p>
      {error&&<p role="alert" className="error">{error}</p>}
      {opening&&<p role="status">A carregar os dados guardados do envio…</p>}
      {loading&&data&&<p role="status">A atualizar — os dados apresentados correspondem à consulta anterior.</p>}
      {!loading&&error&&data&&<p role="status">Os dados e contagens apresentados correspondem à última consulta concluída.</p>}
      {loading&&!data?<p role="status">A carregar envios…</p>:data&&<>
        <div className="shipments-table" tabIndex={0} role="region" aria-label="Lista de envios"><table><thead><tr>{['N.º envio','Remetente / Cliente','Destinatário','Serviço / Rota','Remessa','Data envio','Vencimento','Estado','Valor','Ações'].map(label=><th key={label} scope="col">{label}</th>)}</tr></thead><tbody>
          {data.content.map(row=><tr key={row.id}>
            <td><button className="shipment-number" disabled={opening} onClick={()=>void open(row.id)}>{row.shipmentNumber}</button><small>{row.externalReference}</small></td>
            <td>{row.customerName}<small>{row.customerCode}</small></td>
            <td>{row.recipientDesignation}<small>{row.recipientPostalCode} {row.recipientLocality}, {row.recipientCountry}</small></td>
            <td>{row.routeDesignation}<small>{row.routeCode}</small></td>
            <td>{row.parcelCount} vol.<small>{new Intl.NumberFormat('pt-PT').format(row.actualWeightKg)} kg</small></td>
            <td>{date(row.shipmentDate)}</td><td>{date(row.dueDate)}</td>
            <td><span className={`shipment-state state-${row.shipmentStatus.toLowerCase()}`}>{states[row.shipmentStatus]??row.shipmentStatus}</span></td>
            <td className="money"><span className="shipment-price">{money(row)}</span><small>{row.paymentStatus==='PAID'?'Pago':'Por pagar'}</small></td>
            <td><div className="split-action"><button type="button" className="edit-main" disabled={opening} onClick={()=>void open(row.id)}>Consultar</button><details><summary aria-label={`Mais ações para ${row.shipmentNumber}`}><span className="action-arrow" aria-hidden="true" /></summary><div className="action-dropdown">{canWrite&&row.editable&&prepareShipmentEdit(row)?<button type="button" disabled={opening} onClick={()=>void open(row.id,true)}>Editar</button>:<span className="shipment-no-actions">Sem ações adicionais disponíveis</span>}</div></details></div></td>
          </tr>)}
          {!data.content.length&&<tr><td colSpan={10}>Não existem envios para os filtros selecionados.</td></tr>}
        </tbody></table></div>
        <div className="pagination"><span>{data.totalElements} envios</span><button className="secondary" disabled={loading||!!error||data.page===0} onClick={()=>setFilter(f=>({...f,page:data.page-1}))}>Anterior</button><span>Página {data.page+1} de {Math.max(1,data.totalPages)}</span><button className="secondary" disabled={loading||!!error||data.page+1>=data.totalPages} onClick={()=>setFilter(f=>({...f,page:data.page+1}))}>Seguinte</button></div>
      </>}
    </section>
    {create&&<ShipmentCreate auth={auth} onClose={()=>setCreate(false)} onSaved={()=>{setCreate(false);setExtra(emptyFilters);setStatus('');setQuery('');setFilter({...emptyFilters,query:'',status:'',page:0,revision:filter.revision+1})}}/>}
    {editing?.editRequest&&<ShipmentCreate auth={auth} edit={{...editing,editRequest:editing.editRequest}} onClose={()=>setEditing(null)} onSaved={saved}/>}
    {notes&&<ShipmentNotesEdit auth={auth} shipment={notes} onClose={()=>setNotes(null)} onSaved={saved}/>}
    {selected&&<dialog ref={detailDialog} className="shipment-detail" aria-labelledby="shipment-title" onCancel={()=>setSelected(null)} onClose={()=>setSelected(null)}>
      <div className="partial-head"><h2 id="shipment-title">Envio {selected.shipmentNumber}</h2><button autoFocus className="secondary" onClick={()=>setSelected(null)}>Fechar</button></div>
      {canWrite&&selected.editable&&<div className="row-actions">{prepareShipmentEdit(selected)&&<button onClick={()=>{setEditing(prepareShipmentEdit(selected));setSelected(null)}}>Editar envio</button>}<button className="secondary" onClick={()=>{setNotes(selected);setSelected(null)}}>Editar notas e motorista</button></div>}
      {!selected.editable&&<p>A edição só está disponível para envios criados e ainda por pagar.</p>}
      {canWrite&&selected.editable&&!prepareShipmentEdit(selected)&&<p>Este envio não tem um formulário estruturado guardado. Pode editar notas, motorista e viatura sem alterar os preços.</p>}
      {selected.priceBreakdown&&<p aria-label="Valores guardados">Subtotal antes de taxas: {selected.subtotal==null?'—':money({...selected,total:selected.subtotal})} · {selected.priceBreakdown.feeName??'Sem taxa'}: {money({...selected,total:selected.priceBreakdown.feeAmount})} · IVA: {selected.vat==null?'—':money({...selected,total:selected.vat})} · Total: {money(selected)}</p>}
      <p aria-label="Custos e ganho">Venda total: {money(selected)} · Custos: {selected.totalCosts==null?'Por apurar':money({...selected,total:selected.totalCosts})} · Ganho: {selected.gain==null?'Por apurar':money({...selected,total:selected.gain})}</p>
      {selected.costsStatus==='TEMPORARY_ZERO'&&<p className="field-help">Custos provisoriamente fixados em 0 €. Ganho = venda antes de taxas − custos. As despesas registadas ainda não entram no apuramento.</p>}
      <ShipmentOperationalDetails value={selected.formDetails}/>
      <ShipmentHistory auth={auth} id={selected.id}/>
      {selected.formDetails?.fields&&<details><summary>Dados do formulário guardado</summary><dl>{selected.formDetails.fields.filter(f=>f.label&&f.section!=='Preços e Taxas'&&(f.value||f.checked)).map((f,i)=><div key={i}><dt>{f.section?f.section+' · ':''}{f.label}</dt><dd>{f.checked==null?f.value:f.checked?'Sim':'Não'}</dd></div>)}</dl></details>}
      <dl>{Object.entries({'Cliente':selected.customerName,'Destinatário':selected.recipientDesignation,'Morada':selected.recipientAddress,'Localidade':`${selected.recipientPostalCode} ${selected.recipientLocality}, ${selected.recipientCountry}`,'Rota':selected.routeDesignation,'Data envio':date(selected.shipmentDate),'Vencimento':date(selected.dueDate),'Estado':states[selected.shipmentStatus],'Peso líquido (kg)':selected.actualWeightKg?.toLocaleString('pt-PT',{maximumSignificantDigits:16}),'Peso volumétrico (kg)':selected.volumetricWeightKg?.toLocaleString('pt-PT',{maximumSignificantDigits:16}),'Peso faturável (kg)':selected.chargeableWeightKg?.toLocaleString('pt-PT',{maximumSignificantDigits:16}),'Total':money(selected),'Criado em':date(selected.createdAt),'Criado por':selected.createdBy}).map(([label,value])=><div key={label}><dt>{label}</dt><dd>{value}</dd></div>)}</dl>
    </dialog>}
  </main>
}
