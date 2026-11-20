import {useScopedAuth} from './useScopedAuth'
import { collaboratorOptions } from './collaborator-options'
import { FormEvent, useEffect, useMemo, useRef, useState } from 'react'
import type { AuthSession } from './auth'
import { apiUrl } from './api'
import { ContextualPageHeading } from './ContextualPageHeading'
import type { AuditedReference } from './CollaboratorManagementPages'
import { collaboratorFieldNames, useCollaboratorSave, PersistedCollaboratorsPage } from './CollaboratorPersistence'

const pickupApiUrl = apiUrl
const customerApiUrl = apiUrl

type PickupPoint = {
  id: string; code: string; designation: string
  morningOpen: string | null; morningClose: string | null; afternoonOpen: string | null; afternoonClose: string | null
  address: string; postalCode: string; locality: string; country: string
  email: string | null; phone: string | null; mobile: string | null
  openSaturday: boolean; openSunday: boolean; active: boolean
}
type PickupForm = Omit<PickupPoint, 'id'>
type Page<T> = { content: T[]; page: number; totalElements: number; totalPages: number; first: boolean; last: boolean }
type Recipient = { id: string; code: string | null; designation: string; contactName: string | null; address: string; postalCode: string; locality: string; country: string; email: string | null; phone: string | null; mobile: string | null; lastUsedAt: string }

const emptyPickup: PickupForm = {
  code: '', designation: '', morningOpen: '', morningClose: '', afternoonOpen: '', afternoonClose: '',
  address: '', postalCode: '', locality: '', country: 'PT', email: '', phone: '', mobile: '',
  openSaturday: false, openSunday: false, active: true,
}
const countries = [['PT', 'Portugal'], ['ES', 'Espanha'], ['FR', 'França'], ['DE', 'Alemanha'], ['IT', 'Itália'], ['BE', 'Bélgica'], ['NL', 'Países Baixos']]

export function PickupPointsPage({ auth:sourceAuth }: { auth: AuthSession }) {
  const auth=useScopedAuth(sourceAuth)
  const [points, setPoints] = useState<PickupPoint[]>([])
  const [page, setPage] = useState(0)
  const [pageInfo, setPageInfo] = useState({ totalElements: 0, totalPages: 1, first: true, last: true })
  const [query, setQuery] = useState('')
  const [form, setForm] = useState<PickupForm>(emptyPickup)
  const [editingId, setEditingId] = useState<string | null>(null)
  const [open, setOpen] = useState(false)
  const [loading, setLoading] = useState(false)
  const [error, setError] = useState('')
  const canManage = auth.roles.some(role => role === 'ADMIN' || role === 'OPERATOR' || role === 'FRONT_DESK')
  const canAdminister = auth.roles.includes('ADMIN')
  const visible = useMemo(() => {
    const normalized = query.trim().toLocaleLowerCase('pt-PT')
    return points.filter(point => !normalized || [point.code, point.designation, point.locality, point.postalCode]
      .some(value => value.toLocaleLowerCase('pt-PT').includes(normalized)))
  }, [points, query])

  const currentLoad=useRef<AbortController|null>(null)
  useEffect(()=>()=>currentLoad.current?.abort(),[])
  async function load(targetPage = 0) {
    currentLoad.current?.abort();const controller=new AbortController();currentLoad.current=controller
    setLoading(true)
    try {
      const response = await auth.fetch(`${pickupApiUrl}/pickup-points?page=${targetPage}&size=50`,{signal:controller.signal})
      if (!response.ok) throw new Error('load failed')
      const result = await response.json() as Page<PickupPoint>
      if(controller.signal.aborted)return
      setPoints(result.content); setPage(result.page)
      setPageInfo({ totalElements: result.totalElements, totalPages: result.totalPages || 1, first: result.first, last: result.last }); setError('')
    } catch { if(!controller.signal.aborted)setError('Não foi possível consultar os Pontos Pickup. Verifique as permissões de acesso.') }
    finally { if(!controller.signal.aborted)setLoading(false) }
  }
  useEffect(() => { void load(0) }, [])

  function update<K extends keyof PickupForm>(field: K, value: PickupForm[K]) { setForm(current => ({ ...current, [field]: value })) }
  function create() { setEditingId(null); setForm(emptyPickup); setError(''); setOpen(true) }
  function edit(point: PickupPoint) { const { id, ...values } = point; setEditingId(id); setForm(values); setError(''); setOpen(true) }
  function close() { setOpen(false); setEditingId(null); setForm(emptyPickup); setError('') }

  async function save(event: FormEvent) {
    event.preventDefault(); setError('')
    try {
      const response = await auth.fetch(`${pickupApiUrl}/pickup-points${editingId ? `/${editingId}` : ''}`, {
        method: editingId ? 'PUT' : 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(form),
      })
      if (!response.ok) throw new Error('save failed')
      close(); await load(editingId ? page : 0)
    } catch { setError('Não foi possível guardar o Ponto Pickup. Confirme os dados e tente novamente.') }
  }

  async function changeStatus(point: PickupPoint) {
    try {
      const response = await auth.fetch(`${pickupApiUrl}/pickup-points/${point.id}/status`, { method: 'PATCH', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ active: !point.active }) })
      if (!response.ok) throw new Error('status failed')
      await load(page)
    } catch { setError('Não foi possível alterar o estado do Ponto Pickup.') }
  }

  return <main className="workspace-page entities-page">
    <div className="page-heading"><div><h1>Pontos Pickup</h1></div></div>
    <section className="panel list-panel">
      <div className="entity-list-toolbar"><div className="entity-list-actions">{canManage && <button data-ui-action="create" onClick={create}>+ Novo ponto</button>}</div><div className="entity-list-search"><label>Pesquisar<input value={query} onChange={event => setQuery(event.target.value)} placeholder="Código, nome ou localidade…" /></label></div></div>
      {error && !open && <p className="error">{error}</p>}
      {loading && points.length === 0 ? <p>A carregar…</p> : visible.length === 0 ? (!error&&<p className="empty compact-empty">Não foram encontrados Pontos Pickup.</p>) : <div className="table-wrap customer-table"><table><thead><tr><th>Código</th><th>Designação</th><th>Localidade</th><th>Horário</th><th>Fim de semana</th><th>Estado</th><th>Ações</th></tr></thead><tbody>{visible.map(point => <tr key={point.id}>
        <td><strong className="customer-code">{point.code}</strong></td><td><strong>{point.designation}</strong><small>{point.address}</small></td><td>{point.locality}<small>{point.postalCode} · {point.country}</small></td><td>{schedule(point)}</td><td>{point.openSaturday ? 'Sáb.' : '—'} {point.openSunday ? 'Dom.' : ''}</td><td><span className={point.active ? 'status-dot active' : 'status-dot'} aria-label={point.active ? 'Ativo' : 'Inativo'} /></td><td><div className="row-actions"><button className="compact-action" disabled={!canManage} onClick={() => edit(point)}>Editar</button>{canAdminister && <button className="compact-action secondary" onClick={() => void changeStatus(point)}>{point.active ? 'Inativar' : 'Ativar'}</button>}</div></td>
      </tr>)}</tbody></table></div>}
      <nav className="pagination"><span>{pageInfo.totalElements} pontos · Página {page + 1} de {pageInfo.totalPages}</span><div className="pickup-pagination-actions"><span>{visible.length} de {points.length} pontos</span><button className="secondary" disabled={pageInfo.first} onClick={() => void load(page - 1)}>Anterior</button><button className="secondary" disabled={pageInfo.last} onClick={() => void load(page + 1)}>Seguinte</button></div></nav>
    </section>
    {open && <div className="overlay" onMouseDown={event => { if (event.target === event.currentTarget) close() }}><aside className="partial pickup-partial" role="dialog" aria-modal="true" aria-labelledby="pickup-title"><div className="partial-head"><div><h2 id="pickup-title">{editingId ? 'Editar Ponto Pickup' : 'Adicionar Ponto Pickup'}</h2><p>Campos obrigatórios demarcados com *</p></div><button className="close" onClick={close} aria-label="Fechar">×</button></div>
      <form className="pickup-form form-grid" onSubmit={save}>
        <label className="col-3">Código *<input required maxLength={30} value={form.code} onChange={e => update('code', e.target.value)} /></label>
        <label className="col-9">Designação *<input required maxLength={200} value={form.designation} onChange={e => update('designation', e.target.value)} /></label>
        <fieldset className="schedule-field col-6"><legend>Horário manhã</legend><label>De<input type="time" value={form.morningOpen ?? ''} onChange={e => update('morningOpen', e.target.value)} /></label><label>Até<input type="time" value={form.morningClose ?? ''} onChange={e => update('morningClose', e.target.value)} /></label></fieldset>
        <fieldset className="schedule-field col-6"><legend>Horário tarde</legend><label>De<input type="time" value={form.afternoonOpen ?? ''} onChange={e => update('afternoonOpen', e.target.value)} /></label><label>Até<input type="time" value={form.afternoonClose ?? ''} onChange={e => update('afternoonClose', e.target.value)} /></label></fieldset>
        <label className="col-12">Morada *<input required maxLength={500} value={form.address} onChange={e => update('address', e.target.value)} /></label>
        <label className="col-3">Código Postal *<input required maxLength={20} value={form.postalCode} onChange={e => update('postalCode', e.target.value)} /></label>
        <label className="col-6">Localidade *<input required maxLength={120} value={form.locality} onChange={e => update('locality', e.target.value)} /></label>
        <label className="col-3">País *<select required value={form.country} onChange={e => update('country', e.target.value)}>{countries.map(([code, name]) => <option key={code} value={code}>{name}</option>)}</select></label>
        <label className="col-6">E-mail<input type="email" value={form.email ?? ''} onChange={e => update('email', e.target.value)} /></label>
        <label className="col-3">Telefone<input value={form.phone ?? ''} onChange={e => update('phone', e.target.value)} /></label>
        <label className="col-3">Telemóvel<input value={form.mobile ?? ''} onChange={e => update('mobile', e.target.value)} /></label>
        <div className="check-row col-12"><label className="checkbox"><input type="checkbox" checked={form.openSaturday} onChange={e => update('openSaturday', e.target.checked)} /> Aberto sábado</label><label className="checkbox"><input type="checkbox" checked={form.openSunday} onChange={e => update('openSunday', e.target.checked)} /> Aberto domingo</label><label className="checkbox"><input type="checkbox" checked={form.active} onChange={e => update('active', e.target.checked)} /> Ativo</label></div>
        {error && <p className="error col-12">{error}</p>}<div className="actions col-12"><button type="button" className="secondary" onClick={close}>Cancelar</button><button type="submit">Guardar</button></div>
      </form></aside></div>}
  </main>
}

export function RecipientsPage({ auth:sourceAuth }: { auth: AuthSession }) {
  const auth=useScopedAuth(sourceAuth)
  const [deleting,setDeleting]=useState<string|null>(null)
  const canDelete=auth.roles.includes('ADMIN')
  async function remove(recipient:Recipient){
    if(deleting||!canDelete||!window.confirm(`Eliminar o destinatário «${recipient.designation}»? Os clientes e envios existentes não serão alterados. O destinatário poderá voltar a ser criado numa utilização futura.`))return
    setDeleting(recipient.id);setError('')
    try{const response=await auth.fetch(`${customerApiUrl}/recipients/${recipient.id}`,{method:'DELETE'});if(!response.ok)throw Error();setRecipients(current=>current.filter(item=>item.id!==recipient.id))}
    catch{setError('Não foi possível confirmar a eliminação. Atualize a lista antes de tentar novamente.')}
    finally{setDeleting(null)}
  }
  const [recipients, setRecipients] = useState<Recipient[]>([])
  const [loading, setLoading] = useState(true)
  const [error, setError] = useState('')
  useEffect(() => { const controller=new AbortController();void (async () => { try { const response = await auth.fetch(`${customerApiUrl}/recipients?page=0&size=50`,{signal:controller.signal}); if (!response.ok) throw new Error(); const page = await response.json() as Page<Recipient>; if(!controller.signal.aborted){setRecipients(page.content);setError('')} } catch { if(!controller.signal.aborted)setError('Não foi possível carregar os destinatários.') } finally { if(!controller.signal.aborted)setLoading(false) } })();return()=>controller.abort() }, [auth])
  return <main className="workspace-page entities-page"><div className="page-heading"><div><h1>Destinatários</h1></div></div><section className="panel list-panel">{error && <p className="error" role="alert">{error}</p>}{loading ? <p>A carregar…</p> : recipients.length === 0 ? (!error&&<div className="empty compact-empty"><strong>Ainda não existem destinatários.</strong></div>) : <div className="table-wrap customer-table"><table><thead><tr><th>Código</th><th>Designação</th><th>Contacto</th><th>Morada</th><th>Última utilização</th><th>Ações</th></tr></thead><tbody>{recipients.map(recipient => <tr key={recipient.id}><td><strong className="customer-code">{recipient.code || '—'}</strong></td><td><strong>{recipient.designation}</strong><small>{recipient.contactName || 'Sem pessoa de contacto'}</small></td><td>{recipient.mobile || recipient.phone || '—'}<small>{recipient.email || 'Sem email'}</small></td><td>{recipient.address}<small>{recipient.postalCode} {recipient.locality} · {recipient.country}</small></td><td>{new Intl.DateTimeFormat('pt-PT').format(new Date(recipient.lastUsedAt))}</td><td><button className="compact-action" disabled={!canDelete||deleting!==null} title={!canDelete?'Apenas administradores podem eliminar destinatários':undefined} onClick={()=>void remove(recipient)}>{deleting===recipient.id?'A eliminar…':'Eliminar'}</button></td></tr>)}</tbody></table></div>}</section></main>
}

export function CollaboratorsPage({auth:sourceAuth,onCreate,profiles,categories}: {auth:AuthSession;onCreate:()=>void;profiles:AuditedReference[];categories:AuditedReference[]}) {
  const auth=useScopedAuth(sourceAuth)
  return <PersistedCollaboratorsPage auth={auth} onCreate={onCreate} profiles={profiles} categories={categories}/>
}

export function CollaboratorCreatePage({ auth:sourceAuth, onSaved, onCancel, accountProfiles, professionalCategories, onManageProfiles, onManageCategories }: { auth: AuthSession; onSaved: () => void; onCancel: () => void; accountProfiles: AuditedReference[]; professionalCategories: AuditedReference[]; onManageProfiles: () => void; onManageCategories: () => void }) {
  const auth=useScopedAuth(sourceAuth)
  const {save,saving,error}=useCollaboratorSave(auth,onSaved)
  return <main className="workspace-page entities-page collaborator-page"><ContextualPageHeading trail={['Entidades','Colaboradores']} title="Adicionar colaborador" />
    <form className="panel collaborator-form" onSubmit={save}><fieldset disabled={saving}>
      <div className="collaborator-top-layout">
        <div className="collaborator-top-main">
          <section className="employee-section employee-identification-main"><h2>Identificação</h2><div className="employee-identification-grid">
            <Field label="Código" span="ident-code" disabled placeholder="A atribuir"/>
            <Field label="Nome completo *" span="ident-name"/>
            <SelectField label="Perfil da conta *" className="ident-profile" options={['Selecionar…', ...accountProfiles.filter(profile => profile.active && profile.id !== 'CUSTOMER').map(profile => ({value:profile.id,label:profile.designation}))]} manageHref="/admin/perfis" onManage={onManageProfiles}/>
            <label className="checkbox compact-check ident-active"><input type="checkbox" name="active" defaultChecked/> Ativo</label>
            <Field label="Cód. Abrev." span="ident-abbreviation"/>
            <SelectField label="Género" className="ident-gender" options={collaboratorOptions.gender}/>
            <Field label="Data de nascimento" span="ident-birthdate" type="date"/>
            <SelectField label="Estado civil" className="ident-civil-status" options={collaboratorOptions.civilStatus}/>
            <Field label="Nacionalidade" span="ident-nationality" defaultValue="Portugal"/>
          </div></section>
          <EmployeeSection title="Informação profissional"><Field label="Data de admissão" type="date"/><Field label="Data de demissão" type="date"/><SelectField label="Delegação principal *" options={[{value:'LTFT',label:'LTFT'}]}/><Field label="Cargo ou função"/><SelectField label="Categoria profissional" options={['Selecionar…', ...professionalCategories.filter(category => category.active).map(category => ({value:category.id,label:category.designation}))]} manageHref="/entidades/colaboradores/categorias-profissionais" onManage={onManageCategories}/><Field label="Departamento"/><Field label="Grupos de trabalho" span="span-2"/><Field label="E-mail da empresa" type="email" span="span-2"/><Field label="Telemóvel da empresa"/></EmployeeSection>
        </div>
        <aside className="collaborator-side-column"><label className="employee-photo">Fotografia<div className="photo-placeholder">Sem fotografia</div><input type="file" accept="image/*" disabled/><small>Armazenamento de fotografias ainda indisponível.</small></label><section className="employee-notes"><h2>Notas e observações</h2><textarea name="notes" aria-label="Notas e observações" maxLength={2000} rows={9}/></section></aside>
      </div>
      <div className="collaborator-detail-layout"><EmployeeSection title="Contactos pessoais e residência" className="collaborator-contact-section"><Field label="Morada de residência" span="span-4"/><Field label="Código Postal"/><Field label="Localidade" span="span-2"/><Field label="País" defaultValue="Portugal"/><Field label="E-mail pessoal" type="email" span="span-2"/><Field label="Telemóvel pessoal"/><Field label="Telefone"/><Field label="Pessoa de contacto de emergência" span="span-2"/><Field label="Telemóvel SOS"/><Field label="Telefone SOS"/></EmployeeSection><EmployeeSection title="Dados fiscais e familiares" className="collaborator-fiscal-section"><Field label="Documento de identificação" span="span-2"/><Field label="Contribuinte"/><Field label="N.º Segurança Social"/><SelectField label="Dependentes" options={collaboratorOptions.dependents}/><SelectField label="Rendimentos" options={collaboratorOptions.income}/><SelectField label="Deficiência" options={collaboratorOptions.disability}/></EmployeeSection></div>
      <div className="collaborator-detail-layout"><EmployeeSection title="Formação académica" className="collaborator-academic-section"><SelectField label="Grau académico" options={collaboratorOptions.academicDegree}/><Field label="Instituição de ensino"/><Field label="Curso / Formação" span="span-2"/><Field label="Avaliação"/></EmployeeSection><EmployeeSection title="Informação bancária" className="collaborator-bank-section"><Field label="Nome do banco"/><Field label="IBAN" span="span-2"/><Field label="BIC / SWIFT"/></EmployeeSection></div>
      <EmployeeSection title="Redes sociais"><Field label="LinkedIn" span="span-2"/><Field label="Facebook"/><Field label="X / Twitter"/></EmployeeSection>
      </fieldset>
      <p className="employee-save-note">Guardar cria a ficha do colaborador, que aparece sem acesso em Administração → Utilizadores. Nessa lista pode rever o perfil, definir uma password e criar a conta no Keycloak.</p>
      {error && <p className="error" role="alert">{error}</p>}
      <div className="collaborator-save-actions"><button type="button" className="secondary" disabled={saving} onClick={onCancel}>Cancelar</button><button type="submit" disabled={saving}>{saving?'A guardar…':'Guardar colaborador'}</button></div>
    </form>
  </main>
}

export function SuppliersStandbyPage() { return <main className="workspace-page entities-page"><div className="page-heading"><div><h1>Fornecedores</h1></div><span className="info-chip">Stand by</span></div><section className="panel empty compact-empty"><strong>Funcionalidade em preparação.</strong><p>Não foram criados dados, páginas de manutenção ou endpoints para fornecedores.</p></section></main> }

function EmployeeSection({ title, children, className = '' }: { title: string; children: React.ReactNode; className?: string }) { return <section className={`employee-section ${className}`}><h2>{title}</h2><div className="employee-grid">{children}</div></section> }
function Field({ label, span = '', ...props }: { label: string; span?: string } & React.InputHTMLAttributes<HTMLInputElement>) { return <label className={span}>{label}<input name={collaboratorFieldNames[label]} required={label.endsWith(' *')} maxLength={label==='Nome completo *'?200:300} {...props}/></label> }
function SelectField({ label, options, className = '', manageHref, onManage }: { label: string; options: (string | {value:string;label:string})[]; className?: string; manageHref?: string; onManage?: () => void }) { return <label className={className}><span className="employee-label-row"><span>{label}</span>{manageHref && onManage && <a href={manageHref} onClick={event => { event.preventDefault(); onManage() }}>Gerir</a>}</span><select name={collaboratorFieldNames[label]} required={label.endsWith(' *')}>{options.map(option => typeof option==='string' ? <option key={option} value={option==='Selecionar…'?'':option}>{option}</option> : <option key={option.value} value={option.value}>{option.label}</option>)}</select></label> }
function schedule(point: PickupPoint) { const morning = point.morningOpen && point.morningClose ? `${point.morningOpen.slice(0,5)}–${point.morningClose.slice(0,5)}` : ''; const afternoon = point.afternoonOpen && point.afternoonClose ? `${point.afternoonOpen.slice(0,5)}–${point.afternoonClose.slice(0,5)}` : ''; return [morning, afternoon].filter(Boolean).join(' / ') || '—' }
