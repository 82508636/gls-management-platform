import { collaboratorOptions } from './collaborator-options'
import { useEffect, useRef, useState, type FormEvent } from 'react'
import type { AuthSession } from './auth'
import type { AuditedReference } from './CollaboratorManagementPages'
import { apiUrl } from './api'
import './collaborator-persistence.css'
import { CollaboratorDossier } from './CollaboratorDossier'

export const collaboratorFieldNames: Record<string,string> = {
  'Nome completo *':'fullName','Perfil da conta *':'accountProfileId','Delegação principal *':'agency','Categoria profissional':'professionalCategoryId',
  'Cód. Abrev.':'abbreviation','Género':'gender','Data de nascimento':'birthDate','Estado civil':'civilStatus','Nacionalidade':'nationality',
  'Data de admissão':'admissionDate','Data de demissão':'terminationDate','Cargo ou função':'jobTitle','Departamento':'department','Grupos de trabalho':'workGroups',
  'E-mail da empresa':'companyEmail','Telemóvel da empresa':'companyMobile','Morada de residência':'address','Código Postal':'postalCode','Localidade':'locality',
  'País':'country','E-mail pessoal':'personalEmail','Telemóvel pessoal':'personalMobile','Telefone':'phone','Pessoa de contacto de emergência':'emergencyContact',
  'Telemóvel SOS':'emergencyMobile','Telefone SOS':'emergencyPhone','Documento de identificação':'identityDocument','Contribuinte':'taxNumber','N.º Segurança Social':'socialSecurityNumber',
  'Dependentes':'dependents','Rendimentos':'income','Deficiência':'disability','Grau académico':'academicDegree','Instituição de ensino':'institution','Curso / Formação':'course',
  'Avaliação':'grade','Nome do banco':'bankName','IBAN':'iban','BIC / SWIFT':'swift','LinkedIn':'linkedin','Facebook':'facebook','X / Twitter':'twitter','Notas e observações':'notes',
}
const labels=Object.fromEntries(Object.entries(collaboratorFieldNames).map(([label,key])=>[key,label.replace(/ \*$/,'')]))
type CollaboratorData = {fullName:string;accountProfileId:string;professionalCategoryId:string|null;agency:string;active:boolean;details:Record<string,string>}
type Summary = {id:string;code:string;fullName:string;accountProfileId:string;professionalCategoryId:string|null;agency:string;active:boolean;companyEmail:string;companyMobile:string}
type Detail = {id:string;code:string;data:CollaboratorData;createdAt:string;createdBy:string;updatedAt:string;updatedBy:string}
type Page = {content:Summary[];page:number;size:number;totalElements:number;totalPages:number}
async function read<T>(auth:AuthSession,path:string,init?:RequestInit):Promise<T> {
  const response=await auth.fetch(`${apiUrl}/collaborators${path}`,init)
  if(!response.ok) {
    if(response.status===401)throw new Error('A sessão expirou. Volte a entrar.')
    if(response.status===403)throw new Error('Apenas administradores podem gerir colaboradores.')
    if(response.status>=500)throw new Error('Não foi possível confirmar a operação. Consulte a lista antes de repetir a gravação.')
    const body=await response.json().catch(()=>null)
    throw new Error(body?.message ?? 'Não foi possível validar os dados do colaborador.')
  }
  return response.json()
}
export function useCollaboratorSave(auth:AuthSession,onSaved:()=>void) {
  const [saving,setSaving]=useState(false),[error,setError]=useState(''),busy=useRef(false)
  async function save(event:FormEvent<HTMLFormElement>) {
    event.preventDefault();if(busy.current)return
    const values=new FormData(event.currentTarget),details:Record<string,string>={}
    for(const [key,value] of values.entries()) if(!['fullName','accountProfileId','professionalCategoryId','agency','active'].includes(key) && typeof value==='string')details[key]=value
    const payload:CollaboratorData={fullName:String(values.get('fullName')??''),accountProfileId:String(values.get('accountProfileId')??''),professionalCategoryId:String(values.get('professionalCategoryId')??'')||null,agency:String(values.get('agency')??''),active:values.get('active')==='on',details}
    busy.current=true;setSaving(true);setError('')
    try {await read<Detail>(auth,'',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify(payload)});onSaved()}
    catch(e){setError((e as Error).message)}finally{busy.current=false;setSaving(false)}
  }
  return {save,saving,error}
}
export function PersistedCollaboratorsPage({auth,onCreate,profiles,categories}:{auth:AuthSession;onCreate:()=>void;profiles:AuditedReference[];categories:AuditedReference[]}) {
  const [result,setResult]=useState<Page|null>(null),[loading,setLoading]=useState(true),[error,setError]=useState('')
  const [query,setQuery]=useState(''),[filter,setFilter]=useState({query:'',active:'ALL',page:0}),[active,setActive]=useState('ALL')
  const [detail,setDetail]=useState<Detail|null>(null),[detailLoading,setDetailLoading]=useState(false)
  const [personalDirty,setPersonalDirty]=useState(false),[personalSaving,setPersonalSaving]=useState(false)
  useEffect(()=>{
    const controller=new AbortController();setLoading(true);setError('')
    const params=new URLSearchParams({query:filter.query,page:String(filter.page),size:'25'});if(filter.active!=='ALL')params.set('active',String(filter.active==='ACTIVE'))
    void read<Page>(auth,`?${params}`,{signal:controller.signal}).then(data=>{if(!controller.signal.aborted)setResult(data)}).catch(e=>{if(!controller.signal.aborted)setError(e.message)}).finally(()=>{if(!controller.signal.aborted)setLoading(false)})
    return ()=>controller.abort()
  },[filter])
  async function show(id:string){setDetailLoading(true);setError('');try{setDetail(await read<Detail>(auth,`/${id}`))}catch(e){setError((e as Error).message)}finally{setDetailLoading(false)}}
  const profile=(id:string)=>profiles.find(p=>p.id===id)?.designation ?? id
  return <main className="workspace-page entities-page collaborator-list-page">
    <div className="page-heading"><div><h1>Colaboradores</h1></div></div>
    <section className="panel list-panel"><form className="entity-list-toolbar" onSubmit={e=>{e.preventDefault();setFilter({query,active,page:0})}}><div className="entity-list-actions"><button type="button" data-ui-action="create" onClick={onCreate}>+ Novo colaborador</button></div><div className="entity-list-search"><label>Estado<select value={active} onChange={e=>setActive(e.target.value)}><option value="ALL">Todos</option><option value="ACTIVE">Ativos</option><option value="INACTIVE">Inativos</option></select></label><label>Código ou colaborador<input maxLength={200} placeholder="Pesquisar…" value={query} onChange={e=>setQuery(e.target.value)}/></label><button type="submit">Pesquisar</button></div></form>
      {error && <p role="alert" className="error">{error}</p>}
      {loading&&result&&<p role="status">A atualizar — os dados apresentados correspondem à consulta anterior.</p>}
      {loading&&!result?<p role="status">A carregar colaboradores…</p>:result && <><p className="results-summary">{result.totalElements} colaboradores</p><div className="table-wrap customer-table"><table><thead><tr><th>Código</th><th>Nome completo</th><th>Perfil</th><th>Delegação</th><th>Contactos</th><th>Estado</th><th>Ações</th></tr></thead><tbody>{result.content.map(c=><tr key={c.id}><td>{c.code}</td><td><button className="secondary" disabled={detailLoading} onClick={()=>void show(c.id)}>{c.fullName}</button></td><td>{profile(c.accountProfileId)}</td><td>{c.agency}</td><td>{c.companyEmail || '—'}<small>{c.companyMobile}</small></td><td>{c.active?'Ativo':'Inativo'}</td><td><button className="secondary" disabled={detailLoading} onClick={()=>void show(c.id)}>Consultar</button></td></tr>)}{result.content.length===0 && <tr><td colSpan={7}>Não foram encontrados colaboradores.</td></tr>}</tbody></table></div>
        <div className="pagination"><span>{result.content.length} de {result.totalElements} colaboradores</span><button disabled={filter.page===0} onClick={()=>setFilter({...filter,page:filter.page-1})}>Anterior</button><span>Página {filter.page+1} de {Math.max(1,result.totalPages)}</span><button disabled={filter.page+1>=result.totalPages} onClick={()=>setFilter({...filter,page:filter.page+1})}>Seguinte</button></div></>}
    </section>
    {detail && <CollaboratorDossier auth={auth} id={detail.id} name={`${detail.code} — ${detail.data.fullName}`} heading={<><span>{detail.data.fullName}</span><span aria-hidden="true"> • </span><span>{profile(detail.data.accountProfileId)}</span><span aria-hidden="true"> • </span><span>{categories.find(c=>c.id===detail.data.professionalCategoryId)?.designation??detail.data.professionalCategoryId??'—'}</span><span aria-hidden="true"> • </span><span>{detail.data.agency}-{detail.data.active?'Ativo':'Inativo'} <i className={detail.data.active?'hr-active-light':'hr-inactive-light'} aria-hidden="true"/></span></>} personalDirty={personalDirty} personalSaving={personalSaving} onPersonalDiscard={()=>setPersonalDirty(false)} onClose={()=>{setDetail(null);setPersonalDirty(false)}}><CollaboratorDetails key={detail.updatedAt} auth={auth} detail={detail} onDirty={setPersonalDirty} onSaving={setPersonalSaving} onSaved={saved=>{setDetail(saved);setPersonalDirty(false);setFilter({...filter})}}/></CollaboratorDossier>}
  </main>
}
function CollaboratorDetails({auth,detail,onDirty,onSaving,onSaved}:{auth:AuthSession;detail:Detail;onDirty:(value:boolean)=>void;onSaving:(value:boolean)=>void;onSaved:(detail:Detail)=>void}) {
  const [error,setError]=useState(''),[saving,setSaving]=useState(false),[dirty,setDirty]=useState(false),busy=useRef(false)
  const canEdit=auth.roles.includes('ADMIN')
  async function submit(event:FormEvent<HTMLFormElement>){
    event.preventDefault();if(!canEdit||busy.current)return
    const form=new FormData(event.currentTarget),details:Record<string,string>={...detail.data.details}
    for(const [key,value] of form.entries())if(key!=='fullName')details[key]=String(value)
    busy.current=true;setSaving(true);onSaving(true);setError('')
    try{const saved=await read<Detail>(auth,`/${detail.id}/personal-data`,{method:'PUT',headers:{'Content-Type':'application/json'},body:JSON.stringify({fullName:form.get('fullName'),updatedAt:detail.updatedAt,details})});onSaved(saved)}
    catch(e){setError((e as Error).message)}finally{busy.current=false;setSaving(false);onSaving(false)}
  }
  if(!canEdit)return <dl>{Object.entries(detail.data.details).filter(([,value])=>value).map(([key,value])=><div key={key}><dt>{labels[key]??key}</dt><dd>{value}</dd></div>)}</dl>
  return <form className="hr-personal-form" onSubmit={submit} onChange={()=>{setDirty(true);onDirty(true)}}>
    {error&&<p className="error" role="alert">{error}</p>}
    <fieldset disabled={saving}><div className="hr-grid">
      <label>Nome completo<input name="fullName" required maxLength={200} defaultValue={detail.data.fullName}/></label>
      {Object.entries(labels).filter(([key])=>!['fullName','accountProfileId','professionalCategoryId','agency','active'].includes(key)).map(([key,label])=><label key={key}>{label}{collaboratorOptions[key]?<select aria-label={label} name={key} defaultValue={detail.data.details[key]??''}><option value="">Selecionar…</option>{detail.data.details[key]&&!collaboratorOptions[key].includes(detail.data.details[key])&&<option value={detail.data.details[key]} disabled>Valor anterior — selecione uma opção válida</option>}{collaboratorOptions[key].filter(value=>value!=='Selecionar…').map(value=><option key={value} value={value}>{value}</option>)}</select>:key==='notes'?<textarea aria-label={label} name={key} maxLength={2000} defaultValue={detail.data.details[key]??''}/>:<input aria-label={label} name={key} type={['birthDate','admissionDate','terminationDate'].includes(key)?'date':['companyEmail','personalEmail'].includes(key)?'email':'text'} maxLength={300} defaultValue={detail.data.details[key]??''}/>}</label>)}
    </div><div className="hr-toolbar"><button type="submit" disabled={!dirty}>{saving?'A guardar…':'Guardar dados pessoais'}</button></div></fieldset>
    <p className="employee-save-note">Atualizado por {detail.updatedBy} em {new Date(detail.updatedAt).toLocaleString('pt-PT')}.</p>
  </form>
}
