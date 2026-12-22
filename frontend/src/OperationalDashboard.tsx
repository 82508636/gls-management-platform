import {useEffect,useMemo,useState} from 'react'
import type {AuthSession} from './auth'
import {requestJson} from './ShipmentForms'
import {ContextualPageHeading} from './ContextualPageHeading'
import './operational-dashboard.css'

type Incident={shipmentId:string;shipmentNumber:string;customerName:string;shipmentDate:string;recipientName:string;locality:string}
type Task={shipmentId:string;shipmentNumber:string;customerName:string;customerCode:string;date:string;address:string|null;locality:string|null;designation:string|null;collectionNumber:string|null;driverName:string|null;status:'PENDING'|'ASSIGNED'|'COMPLETED';version:number}
const today=()=>{const d=new Date();return `${d.getFullYear()}-${String(d.getMonth()+1).padStart(2,'0')}-${String(d.getDate()).padStart(2,'0')}`}
const dateLabel=(value:string)=>value?value.split('T')[0].split('-').reverse().join('/'):'—'
const text=(...values:(string|null|undefined)[])=>values.join(' ').toLocaleLowerCase('pt-PT')

export function OperationalDashboard({auth,onOpenShipment}:{auth:AuthSession;onOpenShipment:(id:string)=>void}){
  const driver=auth.roles.includes('DRIVER')
  const staff=!driver&&auth.roles.some(role=>['ADMIN','OPERATOR','ACCOUNTING','FRONT_DESK'].includes(role))
  const canDelete=auth.roles.some(role=>['ADMIN','OPERATOR','FRONT_DESK'].includes(role))&&!driver
  const [tab,setTab]=useState<'incidents'|'tasks'>(driver?'tasks':'incidents'),[day,setDay]=useState(today),[query,setQuery]=useState('')
  const [incidents,setIncidents]=useState<Incident[]>([]),[tasks,setTasks]=useState<Task[]>([]),[loading,setLoading]=useState(true),[error,setError]=useState(''),[revision,setRevision]=useState(0),[busy,setBusy]=useState<string|null>(null)
  useEffect(()=>{
    const c=new AbortController();setLoading(true);setError('');setIncidents([]);setTasks([])
    const incidentsRequest=staff?requestJson<Incident[]>(auth,`/shipments/incidents?date=${encodeURIComponent(day)}`,{signal:c.signal}):Promise.resolve([])
    const taskRequest=requestJson<Task[]>(auth,driver?'/shipments/tasks/driver':'/shipments/tasks',{signal:c.signal})
    Promise.all([incidentsRequest,taskRequest]).then(([i,t])=>{if(!c.signal.aborted){setIncidents(i);setTasks(t)}})
      .catch(e=>{if(!c.signal.aborted)setError(driver?'Não foi possível carregar as tarefas. Verifique a ligação e confirme que a conta está associada a uma ficha ativa de motorista.':(e as Error).message||'Não foi possível carregar o painel.')})
      .finally(()=>{if(!c.signal.aborted)setLoading(false)})
    return()=>c.abort()
  },[auth,day,revision,staff,driver])
  const q=query.trim().toLocaleLowerCase('pt-PT')
  const incidentRows=useMemo(()=>incidents.filter(i=>text(i.shipmentNumber,i.customerName,i.recipientName,i.locality).includes(q)),[incidents,q])
  const pending=useMemo(()=>tasks.filter(t=>t.status==='PENDING'&&t.date<=day&&text(t.shipmentNumber,t.customerCode,t.customerName,t.address,t.locality,t.collectionNumber).includes(q)),[tasks,day,q])
  const assigned=useMemo(()=>driver?tasks.filter(t=>t.status==='ASSIGNED'&&t.date<=day&&text(t.shipmentNumber,t.customerCode,t.customerName,t.address,t.locality,t.collectionNumber).includes(q)):[],[tasks,day,q,driver])
  async function change(row:Task,action:'accept'|'complete'|'delete'){
    if(busy)return
    if(action==='delete'&&!window.confirm('Eliminar esta tarefa? O envio e a recolha mantêm-se.'))return
    setBusy(row.shipmentId);setError('')
    try{
      const path=action==='delete'?`/shipments/tasks/${row.shipmentId}`:`/shipments/tasks/${row.shipmentId}/${action}`
      const body=action==='delete'?{version:row.version,status:'DELETED'}:{version:row.version}
      await requestJson(auth,path,{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify(body)})
      setRevision(v=>v+1)
    }catch(e){setError((e as Error).message||'Não foi possível confirmar a operação. Atualize a lista antes de tentar novamente.')}
    finally{setBusy(null)}
  }
  const row=(t:Task,alreadyAssigned=false)=><tr key={t.shipmentId} className={t.date<day?'dashboard-previous':''}>
    <td>{dateLabel(t.date)}{t.date<day&&<small>Dia anterior</small>}</td><td>{staff?<button type="button" className="link-button" onClick={()=>onOpenShipment(t.shipmentId)}>{t.shipmentNumber}</button>:t.shipmentNumber}</td>
    <td>{t.customerCode} — {t.customerName}</td><td>{t.designation||'—'}</td><td>{t.address||'—'}</td><td>{t.locality||'—'}</td><td>{t.collectionNumber||'—'}</td>
    <td>{driver?<button type="button" disabled={!!busy} onClick={()=>void change(t,alreadyAssigned?'complete':'accept')}>{alreadyAssigned?'Concluir':'Aceitar'}</button>:canDelete?<button type="button" className="secondary" disabled={!!busy} onClick={()=>void change(t,'delete')}>Eliminar</button>:null}</td></tr>
  const taskTable=(items:Task[])=><div className="table-wrap"><table><thead><tr><th>Data</th><th>N.º envio</th><th>Cliente</th><th>Recolha</th><th>Morada</th><th>Localidade</th><th>N.º recolha</th><th>Ações</th></tr></thead><tbody>{items.map(t=>row(t,t.status==='ASSIGNED'))}</tbody></table></div>
  return <main className="workspace-page operational-dashboard"><ContextualPageHeading title="Painel operacional" trail={['Operação']}/><section className="panel dashboard-panel">
    <div className="dashboard-toolbar"><div className="dashboard-tabs" role="tablist" aria-label="Painel operacional">{staff&&<button type="button" role="tab" aria-selected={tab==='incidents'} className={tab==='incidents'?'active':'secondary'} onClick={()=>setTab('incidents')}>Incidências ({loading||error?'—':incidentRows.length})</button>}<button type="button" role="tab" aria-selected={tab==='tasks'} className={tab==='tasks'?'active':'secondary'} onClick={()=>setTab('tasks')}>Tarefas por aceitar ({loading||error?'—':pending.length})</button></div>
      <label>Data <input aria-label="Data do painel" type="date" value={day} onChange={e=>setDay(e.target.value||today())}/></label><button type="button" className="secondary" onClick={()=>setDay(today())}>Hoje</button><label>Pesquisar <input type="search" value={query} onChange={e=>setQuery(e.target.value)} placeholder="Envio, cliente ou localidade"/></label><button type="button" className="secondary" onClick={()=>setRevision(v=>v+1)}>Atualizar</button></div>
    {error&&<p role="alert" className="error">{error}</p>}{loading&&<p role="status">A carregar o painel…</p>}
    {!loading&&!error&&tab==='incidents'&&staff&&<><p className="field-help">São mostrados os envios com estado de incidência. A resolução é efetuada na plataforma GLS. A sincronização de estados com a GLS ainda não está implementada.</p>{incidentRows.length?<div className="table-wrap"><table><thead><tr><th>Data do envio</th><th>N.º envio</th><th>Cliente</th><th>Destinatário</th><th>Localidade</th><th>Estado</th></tr></thead><tbody>{incidentRows.map(i=><tr key={i.shipmentId}><td>{dateLabel(i.shipmentDate)}</td><td><button type="button" className="link-button" onClick={()=>onOpenShipment(i.shipmentId)}>{i.shipmentNumber}</button></td><td>{i.customerName}</td><td>{i.recipientName}</td><td>{i.locality}</td><td>Incidência</td></tr>)}</tbody></table></div>:<p>Não existem envios com incidência para a data selecionada.</p>}</>}
    {!loading&&!error&&tab==='tasks'&&<>{pending.length?taskTable(pending):<p>Não existem tarefas por aceitar para a data selecionada.</p>}{driver&&assigned.length>0&&<><h3>As minhas tarefas aceites</h3>{taskTable(assigned)}</>}</>}
  </section></main>
}
