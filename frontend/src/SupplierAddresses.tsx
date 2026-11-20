import {useEffect,useRef,useState,type FormEvent} from 'react'
import type {AuthSession} from './auth'
import {apiUrl} from './api'
import {countries} from './CustomerFormFields'

type Address={id:string;designation:string;type:'BILLING'|'OPERATION'|'OTHER';street:string;postalCode:string;locality:string;country:string;contactName:string;phone:string;email:string;primary:boolean;active:boolean;version:number}
type Form=Omit<Address,'id'|'version'>&{version?:number}
const blank=():Form=>({designation:'',type:'BILLING',street:'',postalCode:'',locality:'',country:'PT',contactName:'',phone:'',email:'',primary:false,active:true})
const types={BILLING:'Faturação',OPERATION:'Operação',OTHER:'Outra'}
export function SupplierAddresses({auth,supplierId,admin,onBack}:{auth:AuthSession;supplierId:string;admin:boolean;onBack:()=>void}){
  const [rows,setRows]=useState<Address[]>([]),[editing,setEditing]=useState<Address|null>(null),[form,setForm]=useState<Form|null>(null)
  const [loading,setLoading]=useState(true),[busy,setBusy]=useState(false),[error,setError]=useState(''),[revision,setRevision]=useState(0)
  const [uncertain,setUncertain]=useState(false),operation=useRef<{body:string;key:string}|null>(null)
  const base=`${apiUrl}/suppliers/${supplierId}/addresses`
  useEffect(()=>{const c=new AbortController();setLoading(true);setError('');void auth.fetch(base,{signal:c.signal}).then(async r=>{if(!r.ok)throw new Error('Não foi possível carregar as moradas.');return r.json() as Promise<Address[]>}).then(data=>{if(!c.signal.aborted)setRows(data)}).catch(e=>{if(!c.signal.aborted)setError(e.message)}).finally(()=>{if(!c.signal.aborted)setLoading(false)});return()=>c.abort()},[auth,base,revision])
  async function save(event:FormEvent){event.preventDefault();if(!form||busy||uncertain)return;setBusy(true);setError('');try{
    const body=JSON.stringify(form);if(operation.current?.body!==body)operation.current={body,key:crypto.randomUUID()}
    const response=await auth.fetch(base+(editing?'/'+editing.id:''),{method:editing?'PUT':'POST',headers:{'Content-Type':'application/json','Idempotency-Key':operation.current.key},body})
    if(response.status>=500){setUncertain(true);throw new Error('Não foi possível confirmar a gravação. Cancele e confirme a lista antes de tentar novamente.')}
    if(!response.ok)throw new Error(response.status===409?'Esta morada foi alterada. Volte à lista para consultar a versão atual.':response.status===403?'Não tem permissão para alterar moradas.':'Não foi possível guardar a morada. Confirme os campos.')
    setForm(null);setEditing(null);operation.current=null;setRevision(v=>v+1)
  }catch(e){if(e instanceof TypeError){setUncertain(true);setError('A ligação falhou. Cancele e confirme a lista antes de tentar novamente.')}else setError((e as Error).message)}finally{setBusy(false)}}
  function edit(row:Address){const {id:_,...data}=row;operation.current=null;setUncertain(false);setEditing(row);setForm(data);setError('')}
  function field(key:'designation'|'street'|'postalCode'|'locality'|'contactName'|'phone'|'email',label:string,max:number,required=false,type='text'){
    return <label>{label}{required?' *':''}<input type={type} required={required} maxLength={max} value={form?.[key]??''} onChange={e=>setForm(f=>f&&({...f,[key]:e.target.value}))}/></label>
  }
  return <section className="panel supplier-form supplier-addresses" aria-label="Moradas e filiais">
    {error&&<p role="alert">{error}</p>}{loading&&<p role="status">A carregar moradas…</p>}
    {admin&&!form&&<button type="button" onClick={()=>{operation.current=null;setUncertain(false);setEditing(null);setForm(blank())}}>+ Nova morada</button>}
    <div className="supplier-table"><table><thead><tr><th>Designação</th><th>Tipo</th><th>Morada</th><th>Contacto</th><th>Principal</th><th>Estado</th>{admin&&<th>Ações</th>}</tr></thead><tbody>
      {rows.map(row=><tr key={row.id}><td>{row.designation}</td><td>{types[row.type]}</td><td>{row.street}<small>{row.postalCode} {row.locality} · {row.country}</small></td><td>{row.contactName||'—'}<small>{[row.phone,row.email].filter(Boolean).join(' · ')}</small></td><td>{row.primary?'Sim':'Não'}</td><td>{row.active?'Ativa':'Inativa'}</td>{admin&&<td><button type="button" className="secondary" onClick={()=>edit(row)}>Editar</button></td>}</tr>)}
    </tbody></table></div>
    {form&&<form onSubmit={save}><h3>{editing?'Editar morada':'Nova morada'}</h3><fieldset disabled={busy}><div className="supplier-grid">
      {field('designation','Designação',200,true)}<label>Tipo *<select value={form.type} onChange={e=>setForm({...form,type:e.target.value as Form['type']})}>{Object.entries(types).map(([key,label])=><option key={key} value={key}>{label}</option>)}</select></label>
      {field('street','Morada',300,true)}{field('postalCode','Código postal',20,true)}{field('locality','Localidade',120,true)}<label>País *<select value={form.country} required onChange={e=>setForm({...form,country:e.target.value})}>{countries.map(([code,name])=><option key={code} value={code}>{name}</option>)}</select></label>
      {field('contactName','Pessoa de contacto',200)}{field('phone','Telefone',30,false,'tel')}{field('email','E-mail',200,false,'email')}
    </div><div className="supplier-checks"><label><input type="checkbox" checked={form.primary} onChange={e=>setForm({...form,primary:e.target.checked})}/>Morada principal</label><label><input type="checkbox" checked={form.active} onChange={e=>setForm({...form,active:e.target.checked})}/>Morada ativa</label></div>
    <div className="supplier-actions"><button type="button" className="secondary" onClick={()=>{setForm(null);setEditing(null);setUncertain(false);setRevision(v=>v+1)}}>Cancelar</button><button type="submit" disabled={uncertain}>{busy?'A guardar…':'Guardar morada'}</button></div></fieldset></form>}
    <div className="supplier-actions"><button type="button" className="secondary" onClick={onBack}>Voltar aos dados gerais</button></div>
  </section>
}
