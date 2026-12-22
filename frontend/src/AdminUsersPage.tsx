import {useScopedAuth,useLatestRead} from './useScopedAuth'
import { FormEvent, useEffect, useRef, useState } from 'react'
import type { AuthSession, Role } from './auth'
import { apiUrl } from './api'
import './admin-users.css'

type IdentityUser = {
  id: string
  username: string
  email: string
  firstName: string
  lastName: string
  enabled: boolean
  roles: Role[]
}
type Collaborator = { id: string; code: string; fullName: string; accountProfileId: string; professionalCategoryId?:string|null; companyEmail: string; active: boolean }
type AccountLink = { collaboratorId: string; userId: string }

const roles: Role[] = ['ADMIN', 'OPERATOR', 'ACCOUNTING', 'CUSTOMER', 'DRIVER', 'FRONT_DESK']
// Summary of the current backend role policies; these labels do not grant permissions.
const roleSummary: Record<Role,string> = {
  ADMIN:'Administração de utilizadores, colaboradores e configurações; gestão de clientes, Pickup, envios e preços.',
  OPERATOR:'Consultar, criar e editar clientes e Pickup; validar NIF e criar envios. Sem administração de utilizadores.',
  FRONT_DESK:'Operações de atendimento: clientes, Pickup, validação de NIF e criação de envios. Sem administração de utilizadores.',
  ACCOUNTING:'Consulta de clientes, destinatários, Pickup, envios e preços. Sem criação de clientes ou envios.',
  DRIVER:'Pode aceitar e concluir as suas tarefas de recolha quando a conta estiver associada à ficha de motorista. Não tem acesso às incidências nem às áreas administrativas.',
  CUSTOMER:'Perfil de cliente, sem acesso às áreas internas administrativas.'
}
const identityApiUrl = apiUrl
const emptyJoiner = { username: '', email: '', firstName: '', lastName: '', role: 'OPERATOR' as Role, temporaryPassword: '', requirePasswordChange: true, collaboratorId: null as string | null }

export function AdminUsersPage({ auth:sourceAuth, onBack, initialCreate=false }: { auth: AuthSession; onBack: () => void; initialCreate?: boolean }) {
  const auth=useScopedAuth(sourceAuth)
  const [users, setUsers] = useState<IdentityUser[]>([])
  const [collaborators, setCollaborators] = useState<Collaborator[]>([])
  const [links, setLinks] = useState<AccountLink[]>([])
  const [confirmation, setConfirmation] = useState('')
  const [showPassword, setShowPassword] = useState(false)
  const [editingUser, setEditingUser] = useState<IdentityUser | null>(null)
  const [linkingUser,setLinkingUser] = useState<IdentityUser|null>(null)
  const [driverId,setDriverId] = useState('')
  const [editingRole, setEditingRole] = useState<Role>('OPERATOR')
  const [joiner, setJoiner] = useState(emptyJoiner)
  const [formOpen, setFormOpen] = useState(initialCreate)
  const [loading, setLoading] = useState(true)
  const [error, setError] = useState('')
  const [submitting, setSubmitting] = useState(false)
  const [pendingActionId, setPendingActionId] = useState<string | null>(null)
  const submittingRef = useRef(false)
  const pendingActionRef = useRef<string | null>(null)

  function closeJoinerForm() {
    if (submittingRef.current) return
    setFormOpen(false)
    setJoiner(emptyJoiner)
    setConfirmation(''); setShowPassword(false)
    setError('')
  }

  const beginRead=useLatestRead()
  async function load() {
    const signal=beginRead()
    setLoading(true); setError('')
    try {
      const [response, linkResponse] = await Promise.all([auth.fetch(`${identityApiUrl}/admin/users`,{signal}), auth.fetch(`${identityApiUrl}/admin/users/collaborator-links`,{signal})])
      if (!response.ok || !linkResponse.ok) throw new Error('users request failed')
      const allCollaborators: Collaborator[] = []
      for (let page=0; ; page++) {
        const result=await auth.fetch(`${identityApiUrl}/collaborators?page=${page}&size=100`,{signal})
        if(!result.ok) throw new Error('collaborators request failed')
        const data=await result.json() as {content: Collaborator[]; totalPages:number}
        allCollaborators.push(...data.content)
        if(page+1>=data.totalPages) break
      }
      if(signal.aborted)return
      setUsers(await response.json()); setLinks(await linkResponse.json()); setCollaborators(allCollaborators);setError('')
    } catch { if(!signal.aborted)setError('Não foi possível consultar os utilizadores. Verifique as permissões de acesso.') }
    finally { if(!signal.aborted)setLoading(false) }
  }
  useEffect(() => { void load() }, [])
  useEffect(() => {
    if(!formOpen && !editingUser && !linkingUser) return
    const previous=document.activeElement as HTMLElement | null
    const dialog=document.querySelector<HTMLElement>('.admin-users-page [role="dialog"]')
    const focusable=()=>Array.from(dialog?.querySelectorAll<HTMLElement>('button:not(:disabled), input:not(:disabled), select:not(:disabled), [tabindex="0"]') ?? [])
    focusable()[0]?.focus()
    const onKey=(event: KeyboardEvent)=> {
      if(event.key==='Escape' && !submittingRef.current && !pendingActionRef.current) {
        if(formOpen) closeJoinerForm(); else if(linkingUser) setLinkingUser(null); else setEditingUser(null)
      }
      if(event.key==='Tab') {
        const items=focusable(), first=items[0], last=items[items.length-1]
        if(event.shiftKey && document.activeElement===first) {event.preventDefault();last?.focus()}
        else if(!event.shiftKey && document.activeElement===last) {event.preventDefault();first?.focus()}
      }
    }
    document.addEventListener('keydown',onKey)
    return ()=>{document.removeEventListener('keydown',onKey);previous?.focus()}
  },[formOpen,editingUser?.id,linkingUser?.id])

  function openCreate(collaborator?: Collaborator) {
    const names=collaborator?.fullName.trim().split(/\s+/) ?? []
    setJoiner({...emptyJoiner, collaboratorId:collaborator?.id ?? null,
      username:collaborator?.code.toLowerCase() ?? '', firstName:names[0] ?? '', lastName:names.slice(1).join(' '),
      email:collaborator?.companyEmail ?? '',
      role:collaborator && roles.includes(collaborator.accountProfileId as Role) && collaborator.accountProfileId!=='CUSTOMER' ? collaborator.accountProfileId as Role : 'OPERATOR'})
    setConfirmation(''); setShowPassword(false); setError(''); setFormOpen(true)
  }

  async function create(event: FormEvent) {
    event.preventDefault()
    if (submittingRef.current) return
    if(joiner.temporaryPassword!==confirmation) { setError('As passwords não coincidem.'); return }
    submittingRef.current = true; setSubmitting(true); setError('')
    try {
      const response = await auth.fetch(`${identityApiUrl}/admin/users`, { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(joiner) })
      if (response.status===409) throw new Error('Já existe uma conta com esse username ou e-mail. Consulte os utilizadores existentes.')
      if (response.status>=500) throw new Error('Não foi possível confirmar a criação. Consulte os utilizadores antes de repetir o pedido.')
      if (!response.ok) throw new Error('Não foi possível criar a conta. Confirme os dados e a política da password.')
      setFormOpen(false); setJoiner(emptyJoiner); setConfirmation(''); setShowPassword(false); await load()
    } catch(e) { setError(e instanceof Error && e.message.startsWith('Já existe') || e instanceof Error && e.message.startsWith('Não foi possível') ? e.message : 'Não foi possível confirmar a criação. Consulte os utilizadores antes de repetir o pedido.') }
    finally { submittingRef.current = false; setSubmitting(false) }
  }

  async function move(user: IdentityUser, role: Role) {
    if (pendingActionRef.current) return
    pendingActionRef.current = user.id; setPendingActionId(user.id)
    setError('')
    try {
      const response = await auth.fetch(`${identityApiUrl}/admin/users/${encodeURIComponent(user.id)}/role`, { method: 'PUT', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ role }) })
      if (!response.ok) throw new Error('mover request failed')
      setEditingUser(null)
      await load()
    } catch { setError('Não foi possível alterar o perfil. Tente novamente.') }
    finally { pendingActionRef.current = null; setPendingActionId(null) }
  }

  async function leave(user: IdentityUser) {
    if (pendingActionRef.current) return
    if (!window.confirm(`Desativar o utilizador ${user.username} e terminar as suas sessões?`)) return
    pendingActionRef.current = user.id; setPendingActionId(user.id)
    setError('')
    try {
      const response = await auth.fetch(`${identityApiUrl}/admin/users/${encodeURIComponent(user.id)}/leave`, { method: 'POST' })
      if (!response.ok) throw new Error('leaver request failed')
      await load()
    } catch { setError('Não foi possível desativar o utilizador. Tente novamente.') }
    finally { pendingActionRef.current = null; setPendingActionId(null) }
  }

  async function linkDriver(){
    if(!linkingUser||!driverId||pendingActionRef.current)return
    const collaborator=collaborators.find(c=>c.id===driverId)
    if(!collaborator||!window.confirm(`Associar a conta ${linkingUser.username} ao motorista ${collaborator.fullName}?`))return
    pendingActionRef.current=linkingUser.id;setPendingActionId(linkingUser.id);setError('')
    try{
      const response=await auth.fetch(`${identityApiUrl}/admin/users/${encodeURIComponent(linkingUser.id)}/collaborator`,{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify({collaboratorId:driverId})})
      if(response.status===409)throw new Error('A conta ou o motorista já está associado. Atualize a lista.')
      if(!response.ok)throw new Error('Não foi possível confirmar a associação. Verifique a conta e a ficha do motorista.')
      setLinkingUser(null);setDriverId('');await load()
    }catch(e){setError((e as Error).message)}finally{pendingActionRef.current=null;setPendingActionId(null)}
  }

  return <main className="workspace-page admin-users-page">
    <button className="back-link" onClick={onBack}>← Voltar aos clientes</button>
    <section className="hero"><div><p className="eyebrow">Administração</p><h1>Utilizadores</h1><p>Colaboradores e contas de acesso. A ficha ativa não implica acesso à plataforma.</p></div><button data-ui-action="create" onClick={() => openCreate()}>+ Criar conta no Keycloak</button></section>
    <section className="panel">
      <div className="panel-title"><h2>Perfis e acessos</h2><p>As alterações são aplicadas no Keycloak e registadas para auditoria.</p></div>
      {error && !formOpen && <p className="error" role="alert">{error}</p>}
      {loading&&users.length===0 ? <p>A carregar…</p> : <div className="table-wrap"><table><thead><tr><th>Utilizador</th><th>Email</th><th>Perfil</th><th>Estado</th><th>Ações</th></tr></thead><tbody>
        {collaborators.filter(c => !links.some(link => link.collaboratorId===c.id)).map(c => <tr key={c.id}>
          <td><strong>{c.fullName}</strong><small>{c.code}</small></td><td>{c.companyEmail || '—'}</td><td>{c.accountProfileId}</td>
          <td><span className="badge">Sem conta / acesso inativo</span>{!c.active && <small>Ficha inativa</small>}</td>
          <td><button disabled={!c.active} data-ui-action="create" onClick={() => openCreate(c)}>Criar conta no Keycloak</button></td>
        </tr>)}
        {links.filter(link => !users.some(user => user.id===link.userId)).map(link => <tr key={link.collaboratorId}><td>{collaborators.find(c=>c.id===link.collaboratorId)?.fullName ?? link.collaboratorId}</td><td colSpan={4}>Conta associada não encontrada no Keycloak. Requer reconciliação administrativa; não criar outra conta.</td></tr>)}
        {users.map(user => <tr key={user.id}><td><strong>{[user.firstName, user.lastName].filter(Boolean).join(' ') || user.username}</strong><small>{user.username}</small>{links.some(link=>link.userId===user.id) && <small>Conta de colaborador</small>}</td><td>{user.email || '—'}</td><td><button className="secondary" disabled={pendingActionId!==null} onClick={()=>{setEditingUser(user);setEditingRole(user.roles[0] ?? 'OPERATOR');setError('')}}>{user.roles.join(', ') || 'Sem perfil'} · Ver perfil</button></td><td><span className={user.enabled ? 'badge active' : 'badge'}>{user.enabled ? 'Acesso ativo' : 'Acesso inativo'}</span></td><td>{user.enabled&&user.roles.length===1&&user.roles[0]==='DRIVER'&&!links.some(link=>link.userId===user.id)&&<button type="button" className="secondary" disabled={pendingActionId!==null} onClick={()=>{setLinkingUser(user);setDriverId('');setError('')}}>Associar motorista</button>} {user.enabled ? <button className="danger-link" disabled={pendingActionId !== null} onClick={() => void leave(user)}>{pendingActionId === user.id ? 'A processar…' : 'Desativar'}</button> : <span>—</span>}</td></tr>)}
      </tbody></table></div>}
    </section>
    {linkingUser&&<div className="overlay"><aside className="partial" role="dialog" aria-modal="true" aria-labelledby="link-driver-title"><div className="partial-head"><h2 id="link-driver-title">Associar motorista — {linkingUser.username}</h2><button className="close" aria-label="Fechar" disabled={pendingActionId!==null} onClick={()=>setLinkingUser(null)}>×</button></div><p>Selecione uma ficha ativa de motorista sem conta associada.</p><label>Motorista<select value={driverId} onChange={e=>setDriverId(e.target.value)}><option value="">Selecionar…</option>{collaborators.filter(c=>c.active&&(c.accountProfileId==='DRIVER'||['2','3'].includes(c.professionalCategoryId??''))&&!links.some(l=>l.collaboratorId===c.id)).map(c=><option key={c.id} value={c.id}>{c.code} — {c.fullName}</option>)}</select></label>{error&&<p role="alert" className="error">{error}</p>}<div className="actions"><button type="button" className="secondary" disabled={pendingActionId!==null} onClick={()=>setLinkingUser(null)}>Cancelar</button><button type="button" disabled={!driverId||pendingActionId!==null} onClick={()=>void linkDriver()}>Associar</button></div></aside></div>}
    {editingUser && <div className="overlay"><aside className="partial" role="dialog" aria-modal="true" aria-labelledby="profile-title"><div className="partial-head"><h2 id="profile-title">Perfil de {editingUser.username}</h2><button className="close" aria-label="Fechar perfil" disabled={pendingActionId!==null} onClick={()=>setEditingUser(null)}>×</button></div><form onSubmit={event=>{event.preventDefault();void move(editingUser,editingRole)}}><p className="wide">As permissões são definidas pelo perfil de acesso e aplicadas no backend.</p><label>Perfil<select aria-label="Perfil de acesso" value={editingRole} disabled={!editingUser.enabled} onChange={event=>setEditingRole(event.target.value as Role)}>{roles.filter(role=>role!=='CUSTOMER' || !links.some(link=>link.userId===editingUser.id)).map(role=><option key={role}>{role}</option>)}</select></label>{error && <p className="error wide" role="alert">{error}</p>}<div className="actions wide"><button type="button" className="secondary" disabled={pendingActionId!==null} onClick={()=>setEditingUser(null)}>Fechar</button><button disabled={!editingUser.enabled || pendingActionId!==null}>Guardar perfil</button></div></form></aside></div>}
    {formOpen && <div className="overlay" onMouseDown={event => { if (event.target === event.currentTarget) closeJoinerForm() }}><aside className="partial" role="dialog" aria-modal="true" aria-labelledby="joiner-title"><div className="partial-head"><div><h2 id="joiner-title">Criar conta no Keycloak</h2><p>Reveja o perfil e defina a password antes de confirmar. {joiner.collaboratorId ? 'A conta será associada ao colaborador selecionado.' : 'Esta ação não cria uma ficha de colaborador.'}</p></div><button className="close" disabled={submitting} onClick={closeJoinerForm} aria-label="Fechar">×</button></div><form onSubmit={create}>
      <label>Nome<input required maxLength={100} value={joiner.firstName} onChange={event => setJoiner(current => ({ ...current, firstName: event.target.value }))} /></label>
      <label>Apelido<input required maxLength={100} value={joiner.lastName} onChange={event => setJoiner(current => ({ ...current, lastName: event.target.value }))} /></label>
      <label>Username<input required maxLength={100} autoComplete="off" value={joiner.username} onChange={event => setJoiner(current => ({ ...current, username: event.target.value }))} /></label>
      <label>Email<input required type="email" maxLength={254} value={joiner.email} onChange={event => setJoiner(current => ({ ...current, email: event.target.value }))} /></label>
      <label>Perfil<select aria-label="Perfil" value={joiner.role} onChange={event => setJoiner(current => ({ ...current, role: event.target.value as Role }))}>{roles.filter(role=>!joiner.collaboratorId || role!=='CUSTOMER').map(role => <option key={role}>{role}</option>)}</select></label>
      <p className="wide">O perfil determina as permissões de acesso. A profissão do colaborador e o perfil de acesso são independentes.</p>
      <p className="wide" role="status">{roleSummary[joiner.role]}</p>
      <label>Password<input required minLength={12} maxLength={128} type={showPassword?'text':'password'} autoComplete="new-password" value={joiner.temporaryPassword} onChange={event => setJoiner(current => ({ ...current, temporaryPassword: event.target.value }))} /></label>
      <label>Confirmar password<input required minLength={12} maxLength={128} type={showPassword?'text':'password'} autoComplete="new-password" value={confirmation} onChange={event=>setConfirmation(event.target.value)} /></label>
      <button type="button" className="secondary" aria-pressed={showPassword} onClick={()=>setShowPassword(value=>!value)}>{showPassword?'Ocultar password':'Mostrar password'}</button>
      <label className="wide"><input type="checkbox" checked={joiner.requirePasswordChange} onChange={event=>setJoiner(current=>({...current,requirePasswordChange:event.target.checked}))}/>Obrigar a alterar a password no primeiro login</label>
      {error && <p className="error wide" role="alert">{error}</p>}
      <div className="actions wide"><button type="button" className="secondary" disabled={submitting} onClick={closeJoinerForm}>Cancelar</button><button type="submit" disabled={submitting}>{submitting ? 'A criar…' : 'Confirmar e criar conta'}</button></div>
    </form></aside></div>}
  </main>
}
