import { useEffect, useRef, useState, type FormEvent } from 'react'
import type { AuthSession } from './auth'
import { countries, type VatValidationResult } from './CustomerFormFields'
import { apiUrl } from './api'
import { ContextualPageHeading } from './ContextualPageHeading'
import './suppliers.css'

type Address = { country: string; street: string; postalCode: string; locality: string }
type Data = {
  shortName: string; categoryId: string; carrier: boolean; freightForwarder: boolean; active: boolean;
  company: string; billingAddress: Address; vatNumber: string; legalName: string; responsible: string;
  billingAgency: string; withholding: number | null; vatRegime: string; billingEmail: string; trafficEmail: string;
  phone: string; mobile: string; shippingAddress: Address; payment: string; iban: string; swift: string;
  authorizedAgencies: string[]; language: string; notes: string; version?: number;
}
type Audit = { version: number; createdAt: string; createdBy: string; updatedAt: string; updatedBy: string }
type Supplier = Audit & { id: string; code: number; data: Data }
type Category = Audit & { id: string; designation: string; active: boolean; color: string }
const agencies: Record<string,string> = { LTFT01:'[LTFT01] Fafe', LTFT02:'[LTFT02] Taipas' }
const address = (): Address => ({ country:'PT', street:'', postalCode:'', locality:'' })
const empty = (): Data => ({ shortName:'',categoryId:'',carrier:false,freightForwarder:false,active:true,company:'',billingAddress:address(),vatNumber:'',legalName:'',responsible:'',billingAgency:'LTFT01',withholding:null,vatRegime:'NORMAL',billingEmail:'',trafficEmail:'',phone:'',mobile:'',shippingAddress:address(),payment:'DAYS_30',iban:'',swift:'',authorizedAgencies:['LTFT01'],language:'pt-PT',notes:'' })
const options = (values: Record<string,string>) => Object.entries(values).map(([key,label])=><option key={key} value={key}>{label}</option>)
async function request<T>(auth: AuthSession,path: string,init?: RequestInit): Promise<T> {
  const response = await auth.fetch(`${apiUrl}${path}`,init)
  if(!response.ok) {
    if(response.status===504) throw new Error('O pedido excedeu o tempo de espera. Volte à lista e confirme o estado do registo antes de repetir a gravação.')
    const messages: Record<number,string> = { 400:'Confirme os campos obrigatórios e os formatos introduzidos.',401:'A sessão expirou. Volte a entrar.',403:'Não tem permissão para esta operação.',409:'NIF/categoria já existente ou registo alterado por outro utilizador. Atualize a lista.',422:'Confirme o NIF, IBAN, SWIFT, categoria e agências: a agência de faturação deve estar autorizada.' }
    throw new Error(messages[response.status] ?? 'O serviço está indisponível. Tente novamente.')
  }
  return response.json()
}
const json = (method: string,body: unknown): RequestInit => ({ method,headers:{'Content-Type':'application/json'},body:JSON.stringify(body) })

export function SuppliersPage({auth}: {auth: AuthSession}) {
  const [items,setItems]=useState<Supplier[]>([]), [categories,setCategories]=useState<Category[]>([])
  const [loading,setLoading]=useState(true), [error,setError]=useState(''), [query,setQuery]=useState('')
  const [editor,setEditor]=useState<Supplier|'NEW'|null>(null), [manageCategories,setManageCategories]=useState(false)
  const allowed=auth.roles.some(role=>['ADMIN','ACCOUNTING'].includes(role)), admin=auth.roles.includes('ADMIN')
  async function load() {
    setLoading(true); setError('')
    try { const [rows,cats]=await Promise.all([request<Supplier[]>(auth,'/suppliers'),request<Category[]>(auth,'/suppliers/categories')]); setItems(rows);setCategories(cats) }
    catch(e) { setError((e as Error).message) } finally { setLoading(false) }
  }
  useEffect(()=>{ if(allowed) void load() },[allowed])
  if(!allowed) return <main className="workspace-page"><p role="alert">Apenas Administração e Contabilidade podem consultar fornecedores.</p></main>
  return <main className="workspace-page suppliers-page">
    <ContextualPageHeading title="Fornecedores" trail={['Entidades','Fornecedores']}/>
    {error && <p role="alert">{error} <button onClick={()=>void load()}>Tentar novamente</button></p>}
    {editor ? <SupplierEditor key={editor==='NEW'?'new':editor.id} auth={auth} supplier={editor==='NEW'?null:editor} categories={categories} admin={admin} onCategories={()=>setManageCategories(true)} onClose={()=>setEditor(null)} onSaved={()=>{setEditor(null);void load()}}/> : <section className="panel">
      <div className="supplier-toolbar">{admin && <button disabled={loading || !!error} onClick={()=>setEditor('NEW')}>+ Novo fornecedor</button>}
        {admin && <button className="secondary" onClick={()=>setManageCategories(true)}>Gerir categorias</button>}
        <label>Pesquisar<input type="search" value={query} onChange={e=>setQuery(e.target.value)} placeholder="Código, designação ou NIF"/></label>
      </div>
      {loading ? <p role="status">A carregar fornecedores…</p> : !error && <div className="supplier-table"><table><thead><tr><th>Código</th><th>Designação</th><th>Categoria</th><th>NIF</th><th>Transportador</th><th>Estado</th><th>Ações</th></tr></thead><tbody>
        {items.filter(s=>`${s.code} ${s.data.shortName} ${s.data.legalName} ${s.data.vatNumber}`.toLocaleLowerCase('pt').includes(query.toLocaleLowerCase('pt'))).map(s=><tr key={s.id}><td>{s.code}</td><td>{s.data.shortName}</td><td>{categories.find(c=>c.id===s.data.categoryId)?.designation ?? 'Indisponível'}</td><td>{s.data.vatNumber || '—'}</td><td>{s.data.carrier?'Sim':'Não'}</td><td>{s.data.active?'Ativo':'Inativo'}</td><td><button className="secondary" onClick={()=>setEditor(s)}>{admin?'Editar':'Consultar'}</button></td></tr>)}
      </tbody></table>{items.length===0 && <p>Ainda não existem fornecedores.</p>}</div>}
    </section>}
    {manageCategories && <Categories auth={auth} categories={categories} onUpdated={async()=>setCategories(await request<Category[]>(auth,'/suppliers/categories'))} onClose={()=>setManageCategories(false)}/>}
  </main>
}

function SupplierEditor({auth,supplier,categories,admin,onCategories,onClose,onSaved}: {auth:AuthSession;supplier:Supplier|null;categories:Category[];admin:boolean;onCategories:()=>void;onClose:()=>void;onSaved:()=>void}) {
  const [form,setForm]=useState<Data>(()=>supplier?structuredClone({...supplier.data,version:supplier.version}):empty())
  const [saving,setSaving]=useState(false),[error,setError]=useState(''),[validating,setValidating]=useState(false),[vatMessage,setVatMessage]=useState('')
  const revision=useRef(0)
  useEffect(()=>()=>{revision.current++},[])
  function update<K extends keyof Data>(key:K,value:Data[K]) { revision.current++;setForm(old=>({...old,[key]:value})) }
  function text(key:keyof Data,label:string,max=200,required=false,type='text') {
    return <label>{label}{required?' *':''}<input type={type} maxLength={max} required={required} value={String(form[key]??'')} onChange={e=>update(key,e.target.value as never)}/></label>
  }
  function select(key:keyof Data,label:string,values:Record<string,string>) { return <label>{label}<select value={String(form[key])} onChange={e=>update(key,e.target.value as never)}>{options(values)}</select></label> }
  function addressFields(key:'billingAddress'|'shippingAddress') {
    return <div className="supplier-grid"><label className="supplier-wide">Morada<input maxLength={300} value={form[key].street} onChange={e=>update(key,{...form[key],street:e.target.value})}/></label>
      <label>Código postal<input maxLength={20} value={form[key].postalCode} onChange={e=>update(key,{...form[key],postalCode:e.target.value})}/></label>
      <label>Localidade<input maxLength={120} value={form[key].locality} onChange={e=>update(key,{...form[key],locality:e.target.value})}/></label>
    </div>
  }
  function country(key:'billingAddress'|'shippingAddress') { return <label>País *<select required value={form[key].country} onChange={e=>{setVatMessage('');update(key,{...form[key],country:e.target.value})}}>{countries.map(([code,name])=><option key={code} value={code}>{name}</option>)}</select></label> }
  async function validateVat() {
    setValidating(true);setVatMessage('');const currentRevision=revision.current
    try {
      const result=await request<VatValidationResult>(auth,'/vat-validations',{...json('POST',{countryCode:form.billingAddress.country,vatNumber:form.vatNumber,subjectType:'COMPANY'}),signal:AbortSignal.timeout(20000)})
      if(revision.current!==currentRevision) {setVatMessage('Os dados foram alterados. Valide novamente para preencher a morada.');return}
      if(result.viesStatus==='VALID') {
        setForm(old=>({...old,legalName:result.registeredName || old.legalName,billingAddress:{...old.billingAddress,street:result.registeredAddress || old.billingAddress.street,postalCode:result.registeredPostalCode || old.billingAddress.postalCode,locality:result.registeredLocality || old.billingAddress.locality}}))
        setVatMessage('NIF confirmado no VIES. Dados fiscais preenchidos quando disponibilizados; reveja antes de guardar.')
      } else setVatMessage(!result.formatValid?'NIF com formato ou dígito de controlo inválido.':result.viesStatus==='NOT_VALID'?'NIF não confirmado no VIES.':result.viesStatus==='UNAVAILABLE'?'O VIES está temporariamente indisponível.':'Validação estrutural concluída; não houve confirmação VIES.')
    } catch(e) {setVatMessage((e as Error).name==='TimeoutError'?'O VIES excedeu o tempo de espera.':(e as Error).message)} finally {setValidating(false)}
  }
  async function save(event:FormEvent) {
    event.preventDefault();setSaving(true);setError('')
    try {await request(auth,`/suppliers${supplier?`/${supplier.id}`:''}`,json(supplier?'PUT':'POST',form));onSaved()}
    catch(e) {setError((e as Error).message)} finally {setSaving(false)}
  }
  return <div className="supplier-layout"><aside className="panel"><strong>Dados gerais</strong>{['Conta corrente','Moradas e filiais','Certificados e validades','Documentação'].map(label=><div key={label} className="supplier-pending">{label}<small>Por implementar</small></div>)}</aside>
    <form className="panel supplier-form" onSubmit={save}><h2>{supplier?`${admin?'Editar':'Consultar'} fornecedor ${supplier.code}`:'Novo fornecedor'}</h2>
      <fieldset disabled={!admin || saving}>
        <div className="supplier-grid supplier-top"><label>Código<input readOnly value={supplier?.code??'Automático'}/></label>{text('shortName','Designação curta',100,true)}
          <div><div className="supplier-category-heading"><label htmlFor="supplier-category">Categoria *</label>{admin && <button className="supplier-link" type="button" onClick={onCategories}>Gerir categorias</button>}</div><select id="supplier-category" required value={form.categoryId} onChange={e=>update('categoryId',e.target.value)}><option value="">Selecionar…</option>{categories.map(c=><option key={c.id} value={c.id} disabled={!c.active && c.id!==supplier?.data.categoryId}>{c.designation}{c.active?'':' (inativa)'}</option>)}</select></div>
          {text('company','Empresa',200,true)}
        </div>
        <div className="supplier-checks">{(['carrier','freightForwarder','active'] as const).map((key,index)=><label key={key}><input type="checkbox" checked={form[key]} onChange={e=>update(key,e.target.checked)}/>{['É transportador','É agente transitário','Fornecedor ativo'][index]}</label>)}</div>
        <div className="supplier-columns"><section><h3>Dados de faturação</h3><div className="supplier-grid">{country('billingAddress')}
          <label>NIF<div className="supplier-inline"><input maxLength={32} value={form.vatNumber} onChange={e=>{setVatMessage('');update('vatNumber',e.target.value)}}/><button type="button" disabled={validating || !form.vatNumber.trim()} onClick={()=>void validateVat()}>{validating?'A validar…':'Validar'}</button></div></label>
          <div className="supplier-wide">{text('legalName','Designação social')}</div></div>
          {vatMessage && <p role="status">{vatMessage}</p>}{addressFields('billingAddress')}
          <div className="supplier-grid">{text('responsible','Responsável',120)}{select('billingAgency','Agência de faturação *',agencies)}
            <label>Retenção na fonte (%)<input type="number" min="0" max="100" step="0.01" value={form.withholding??''} onChange={e=>update('withholding',e.target.value===''?null:Number(e.target.value))}/></label>
            {select('vatRegime','Regime de IVA *',{NORMAL:'Normal',EXEMPT:'Isento',REVERSE_CHARGE:'Autoliquidação'})}</div>
        </section><section><h3>Dados de contacto</h3><div className="supplier-grid">{text('billingEmail','E-mail de faturação',200,false,'email')}{text('trafficEmail','E-mail de tráfego e gestão de cargas',200,false,'email')}{text('phone','Telefone',30,false,'tel')}{text('mobile','Telemóvel',30,false,'tel')}</div>
          <h3>Agências autorizadas *</h3><div className="supplier-checks">{Object.entries(agencies).map(([id,label])=><label key={id}><input type="checkbox" checked={form.authorizedAgencies.includes(id)} onChange={e=>update('authorizedAgencies',e.target.checked?[...form.authorizedAgencies,id]:form.authorizedAgencies.filter(a=>a!==id))}/>{label}</label>)}</div><small>A agência de faturação deve estar autorizada.</small>
          <h3>Outros dados</h3>{select('language','Preferência de idioma *',{'pt-PT':'Português (Portugal)',en:'Inglês',es:'Espanhol',fr:'Francês'})}
          <label htmlFor="supplier-notes">Observações</label><textarea id="supplier-notes" rows={4} maxLength={4000} value={form.notes} onChange={e=>update('notes',e.target.value)}/>
        </section><section><h3>Dados de expedição</h3><button type="button" className="secondary" onClick={()=>update('shippingAddress',{...form.billingAddress})}>Copiar morada fiscal</button>{country('shippingAddress')}{addressFields('shippingAddress')}</section>
        <section><h3>Condições de pagamento</h3>{select('payment','Pagamento',{IMMEDIATE:'Pronto pagamento',DAYS_15:'A 15 dias',DAYS_30:'A 30 dias',DAYS_60:'A 60 dias',DAYS_90:'A 90 dias'})}<div className="supplier-grid">{text('iban','IBAN para pagamentos',42)}{text('swift','SWIFT / BIC',11)}</div></section></div>
      </fieldset>
      {error && <p role="alert">{error}</p>}
      {supplier && <small>Criado por {supplier.createdBy} em {new Date(supplier.createdAt).toLocaleString('pt-PT')}. Alterado por {supplier.updatedBy} em {new Date(supplier.updatedAt).toLocaleString('pt-PT')}.</small>}
      <p className="supplier-pending">Integração com programa de faturação ainda não disponível. Guardar regista apenas o fornecedor nesta plataforma.</p>
      <div className="supplier-actions"><button type="button" className="secondary" disabled={saving} onClick={onClose}>Voltar</button>{admin && <button disabled={saving || validating} type="submit">{saving?'A guardar…':'Guardar fornecedor'}</button>}</div>
    </form></div>
}

function Categories({auth,categories,onUpdated,onClose}: {auth:AuthSession;categories:Category[];onUpdated:()=>Promise<void>;onClose:()=>void}) {
  const ref=useRef<HTMLDialogElement>(null),[editing,setEditing]=useState<Category|null>(null),[name,setName]=useState(''),[active,setActive]=useState(true),[color,setColor]=useState('#1f5a85'),[saving,setSaving]=useState(false),[error,setError]=useState('')
  const [query,setQuery]=useState(''),[page,setPage]=useState(0),[size,setSize]=useState(50),[descending,setDescending]=useState(true)
  useEffect(()=>{ref.current?.showModal()},[])
  function reset() {setEditing(null);setName('');setActive(true);setColor('#1f5a85')}
  const filtered=categories.filter(c=>c.designation.toLocaleLowerCase('pt').includes(query.toLocaleLowerCase('pt')))
    .sort((a,b)=>(descending?-1:1)*a.designation.localeCompare(b.designation,'pt'))
  const pages=Math.max(1,Math.ceil(filtered.length/size)), currentPage=Math.min(page,pages-1)
  async function save(event:FormEvent) {
    event.preventDefault();setSaving(true);setError('')
    try {await request(auth,`/suppliers/categories${editing?`/${editing.id}`:''}`,json(editing?'PUT':'POST',{designation:name,active,color,version:editing?.version}));await onUpdated();reset()}
    catch(e) {setError((e as Error).message)} finally {setSaving(false)}
  }
  async function toggle(category:Category) {
    if(!window.confirm(`${category.active?'Desativar':'Reativar'} a categoria “${category.designation}”?${category.active?' Os fornecedores associados serão preservados.':''}`)) return
    setSaving(true);setError('')
    try {await request(auth,`/suppliers/categories/${category.id}`,json('PUT',{designation:category.designation,active:!category.active,color:category.color,version:category.version}));await onUpdated();if(editing?.id===category.id)reset()}
    catch(e) {setError((e as Error).message)} finally {setSaving(false)}
  }
  return <dialog className="supplier-category-dialog" ref={ref} onCancel={e=>{e.preventDefault();if(!saving)onClose()}} aria-labelledby="supplier-categories-title"><h2 id="supplier-categories-title">Categorias de fornecedores</h2>
    <form onSubmit={save}><fieldset disabled={saving} className="supplier-category-fields">
      <label>Designação *<input required maxLength={100} value={name} onChange={e=>setName(e.target.value)}/></label>
      <label>Cor<input type="color" value={color} onChange={e=>setColor(e.target.value)}/></label>
      <label className="supplier-checks"><input type="checkbox" checked={active} onChange={e=>setActive(e.target.checked)}/>Ativa</label>
      <div className="supplier-category-form-actions"><button>{saving?'A guardar…':editing?'Guardar categoria':'Adicionar categoria'}</button>{editing && <button type="button" className="secondary" onClick={reset}>Cancelar edição</button>}</div>
    </fieldset></form>
    {error && <p role="alert">{error}</p>}
    <label className="supplier-category-search">Pesquisar categorias<input type="search" value={query} onChange={e=>{setQuery(e.target.value);setPage(0)}}/></label>
    <div className="supplier-category-table"><table><thead><tr><th><button type="button" onClick={()=>{setDescending(!descending);setPage(0)}}>Designação {descending?'▾':'▴'}</button></th><th>Ações</th></tr></thead><tbody>
      {filtered.slice(currentPage*size,(currentPage+1)*size).map(c=><tr key={c.id}><td><span className="supplier-category-color" style={{backgroundColor:c.color}} aria-hidden="true"/>{c.designation}{!c.active && <small> — Inativa</small>}</td><td className="supplier-category-actions">
        <button type="button" className="secondary" disabled={saving} aria-label={`Editar ${c.designation}`} title="Editar" onClick={()=>{setEditing(c);setName(c.designation);setActive(c.active);setColor(c.color);ref.current?.scrollTo({top:0})}}>✎</button>
        <button type="button" className="secondary" disabled={saving} aria-label={`${c.active?'Desativar':'Reativar'} ${c.designation}`} title={c.active?'Desativar (preservar histórico)':'Reativar'} onClick={()=>void toggle(c)}>{c.active?'⏸':'↻'}</button>
      </td></tr>)}
      {filtered.length===0 && <tr><td colSpan={2}>Não foram encontradas categorias.</td></tr>}
    </tbody></table></div>
    <div className="supplier-category-footer"><label>Ver<select value={size} onChange={e=>{setSize(Number(e.target.value));setPage(0)}}>{[10,25,50].map(n=><option key={n} value={n}>{n}</option>)}</select></label><span>{filtered.length} categorias</span><button type="button" className="secondary" disabled={currentPage===0} onClick={()=>setPage(currentPage-1)} aria-label="Página anterior">‹</button><span>{currentPage+1} / {pages}</span><button type="button" className="secondary" disabled={currentPage+1>=pages} onClick={()=>setPage(currentPage+1)} aria-label="Página seguinte">›</button></div>
    <p className="supplier-pending">Desativar mantém o histórico e os fornecedores associados.</p><button type="button" disabled={saving} onClick={onClose}>Fechar</button>
  </dialog>
}
