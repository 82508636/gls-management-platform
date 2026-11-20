import { useEffect, useState } from 'react'
import type { AuthSession } from './auth'
import { requestJson,EditorDialog } from './ShipmentForms'
import {ShipmentCreate} from './ShipmentComposer'
import {ShipmentOperationalDetails} from './ShipmentOperationalDetails'
import {PickupTasks} from './PickupTasks'
import type {ShipmentEdit} from './shipmentEdit'
type Data={customerId:string;requestedDate:string;fromTime:string|null;toTime:string|null;contactName:string;phone:string;address:string;postalCode:string;locality:string;country:string;parcelCount:number;weightKg:number;notes:string}
type Collection={id:string;number:string;customerName:string;status:string;data:Data;version:number;shipmentId:string|null;shipmentNumber:string|null}
type LinkedShipment=ShipmentEdit&{editable:boolean;formDetails:unknown;recipientDesignation:string;recipientAddress:string;recipientPostalCode:string;recipientLocality:string;recipientCountry:string}
const states:Record<string,string>={REQUESTED:'Pendente',SCHEDULED:'Agendada',IN_COLLECTION:'Em recolha',COLLECTED:'Recolhida',CANCELLED:'Cancelada'}
const nextState:Record<string,string>={REQUESTED:'SCHEDULED',SCHEDULED:'IN_COLLECTION',IN_COLLECTION:'COLLECTED'}
const terminal=(row:Collection)=>['COLLECTED','CANCELLED'].includes(row.status)
export function CollectionRequests({auth,onBack}:{auth:AuthSession;onBack:()=>void}){
  const canWrite=auth.roles.some(r=>['ADMIN','OPERATOR','FRONT_DESK'].includes(r))
  const [create,setCreate]=useState(false),[editing,setEditing]=useState<{row:Collection;shipment:LinkedShipment}|null>(null),[selected,setSelected]=useState<{row:Collection;shipment:LinkedShipment|null}|null>(null)
  const [filter,setFilter]=useState({query:'',status:'',page:0,revision:0}),[query,setQuery]=useState('')
  const [result,setResult]=useState<{content:Collection[];page:number;totalPages:number;totalElements:number}|null>(null)
  const [loading,setLoading]=useState(true),[error,setError]=useState(''),[busy,setBusy]=useState(false)
  const [tasks,setTasks]=useState(false)
  function refresh(){setFilter(f=>({...f,revision:f.revision+1}))}
  useEffect(()=>{
    const controller=new AbortController();setLoading(true);setError('')
    const params=new URLSearchParams({query:filter.query,page:String(filter.page),size:'25'});if(filter.status)params.set('status',filter.status)
    void requestJson<{content:Collection[];page:number;totalPages:number;totalElements:number}>(auth,'/shipments/collections?'+params,{signal:controller.signal}).then(r=>{if(!controller.signal.aborted)setResult(r)}).catch(e=>{if(!controller.signal.aborted)setError(e.message)}).finally(()=>{if(!controller.signal.aborted)setLoading(false)})
    return()=>controller.abort()
  },[filter,auth])
  async function open(row:Collection,edit=false){
    setBusy(true);setError('')
    try{
      const current=await requestJson<Collection>(auth,`/shipments/collections/${row.id}`)
      const shipment=current.shipmentId?await requestJson<LinkedShipment>(auth,`/shipments/${current.shipmentId}`):null
      if(edit&&shipment?.editable&&shipment.editRequest&&!terminal(current))setEditing({row:current,shipment})
      else setSelected({row:current,shipment})
    }catch(e){setError((e as Error).message)}finally{setBusy(false)}
  }
  async function changeStatus(row:Collection,status:string){
    if(busy||!window.confirm(`Marcar ${row.number} como ${states[status].toLowerCase()}?`))return
    setBusy(true);setError('')
    try{await requestJson(auth,`/shipments/collections/${row.id}/status`,{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify({version:row.version,status})});refresh()}
    catch(e){setError((e as Error).message)}finally{setBusy(false)}
  }
  return <section className="panel shipments-panel">
    <form className="shipments-toolbar" onSubmit={e=>{e.preventDefault();setFilter({...filter,query,page:0,revision:filter.revision+1})}}>
      {canWrite&&<button type="button" data-ui-action="create" onClick={()=>setCreate(true)}>+ Nova recolha</button>}
      <button type="button" className="secondary" onClick={onBack}>Ver envios</button>{canWrite&&<button type="button" className="secondary" onClick={()=>setTasks(true)}>Gestor de tarefas</button>}
      <button type="button" className="secondary" onClick={()=>{setQuery('');setFilter(f=>({query:'',status:'',page:0,revision:f.revision+1}))}}>Limpar filtros</button>
      <label>Estado<select aria-label="Estado da recolha" value={filter.status} onChange={e=>setFilter({...filter,status:e.target.value,page:0})}><option value="">Todos</option>{Object.entries(states).map(([key,label])=><option key={key} value={key}>{label}</option>)}</select></label>
      <label className="shipments-search">Pesquisar<input aria-label="Pesquisar recolhas" type="search" maxLength={200} value={query} onChange={e=>setQuery(e.target.value)}/></label><button>Pesquisar</button>
    </form>
    {tasks&&<PickupTasks auth={auth} onClose={()=>{setTasks(false);refresh()}}/>}
    <p className="shipments-note">Recolhas fora da zona de ação. Cada nova recolha cria o seu envio associado; o custo da recolha não é incluído no envio.</p>
    {error&&<p role="alert" className="error">{error}</p>}
    {loading&&result&&<p role="status">A atualizar — os dados apresentados correspondem à consulta anterior.</p>}
    {loading&&!result?<p role="status">A carregar recolhas…</p>:result&&<>
      <div className="shipments-table" tabIndex={0} role="region" aria-label="Pedidos de recolha"><table><thead><tr>{['Referência','Cliente','Contacto','Morada','Data / Horário','Remessa','Estado','Ações'].map(t=><th key={t}>{t}</th>)}</tr></thead><tbody>
        {result.content.map(row=><tr key={row.id}><td>{row.number}<small>{row.shipmentNumber??'Pedido antigo sem envio'}</small></td><td>{row.customerName}</td><td>{row.data.contactName}<small>{row.data.phone}</small></td><td>{row.data.address}<small>{row.data.postalCode} {row.data.locality}, {row.data.country}</small></td><td>{row.data.requestedDate.split('-').reverse().join('/')}<small>{row.data.fromTime?row.data.fromTime.slice(0,5)+'–'+row.data.toTime?.slice(0,5):'Sem horário'}</small></td><td>{row.data.parcelCount} vol.<small>{row.data.weightKg} kg</small></td><td>{states[row.status]}</td><td><div className="row-actions">
          <button disabled={busy} className="secondary" onClick={()=>void open(row)}>Consultar</button>
          {canWrite&&!terminal(row)&&<>{row.shipmentId&&<button disabled={busy} className="secondary" onClick={()=>void open(row,true)}>Editar</button>}<button disabled={busy} className="secondary" onClick={()=>void changeStatus(row,nextState[row.status])}>{states[nextState[row.status]]}</button><button disabled={busy} className="danger-link" onClick={()=>void changeStatus(row,'CANCELLED')}>Cancelar</button></>}
        </div></td></tr>)}
        {!result.content.length&&<tr><td colSpan={8}>Não existem pedidos de recolha para estes filtros.</td></tr>}
      </tbody></table></div>
      <div className="pagination"><span>{result.totalElements} recolhas</span><button className="secondary" disabled={loading||!!error||!result.page} onClick={()=>setFilter({...filter,page:result.page-1})}>Anterior</button><span>{result.page+1} / {Math.max(1,result.totalPages)}</span><button className="secondary" disabled={loading||!!error||result.page+1>=result.totalPages} onClick={()=>setFilter({...filter,page:result.page+1})}>Seguinte</button></div>
    </>}
    {create&&<ShipmentCreate auth={auth} collection={{}} onClose={()=>setCreate(false)} onSaved={()=>{setCreate(false);setQuery('');setFilter(f=>({query:'',status:'',page:0,revision:f.revision+1}))}}/>}
    {editing&&<ShipmentCreate auth={auth} collection={editing.row} edit={editing.shipment} onClose={()=>setEditing(null)} onSaved={()=>{setEditing(null);refresh()}}/>}
    {selected&&<EditorDialog title={'Recolha '+selected.row.number} onClose={()=>setSelected(null)}><div className="panel"><p>{selected.row.customerName} · {states[selected.row.status]}</p><p>Envio associado: {selected.row.shipmentNumber??'Sem envio (pedido antigo)'}</p><p>{selected.row.data.requestedDate} · {selected.row.data.parcelCount} volumes · {selected.row.data.weightKg} kg</p><p>{selected.row.data.address}, {selected.row.data.postalCode} {selected.row.data.locality} · {selected.row.data.country}</p><p>{selected.row.data.contactName} · {selected.row.data.phone}</p><p>Custo da recolha: não configurado; separado do envio.</p>{selected.shipment&&<><h3>Entrega</h3><p>{selected.shipment.recipientDesignation} · {selected.shipment.recipientAddress} · {selected.shipment.recipientPostalCode} {selected.shipment.recipientLocality} · {selected.shipment.recipientCountry}</p><ShipmentOperationalDetails value={selected.shipment.formDetails}/></>}</div></EditorDialog>}
  </section>
}
