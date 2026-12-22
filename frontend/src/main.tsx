import { FormEvent, StrictMode, useEffect, useMemo, useRef, useState } from 'react'
import { createRoot } from 'react-dom/client'
import { apiUrl } from './api'
import type { Customer, CustomerService } from './domain'
import { downloadPendingServicesPdf } from './pdfReport'
import { AuthSession, initializeAuth, subscribeSession } from './auth'
import { AdminUsersPage } from './AdminUsersPage'
import { CustomerFormFields, type VatValidationRequest, type VatValidationResult } from './CustomerFormFields'
import {CustomerPricing} from './CustomerPricing'
import {CustomerAgreements} from './CustomerAgreements'
import {EditorDialog} from './ShipmentForms'
import { CollaboratorCreatePage, CollaboratorsPage, PickupPointsPage, RecipientsPage } from './EntitiesPages'
import { SuppliersPage } from './SuppliersPage'
import { type AuditedReference, ReferenceManagementPage } from './CollaboratorManagementPages'
import { PricingPlansPage } from './PricingPages'
import { BillingZonesPage, OperationalServiceEditorPage, OperationalServicesPage, ServiceGroupsPage } from './OperationalServicesPages'
import { AdditionalFeesPage } from './AdditionalFeesPage'
import ltftLogoUrl from './assets/ltft-logo.jpg'
import { ShipmentsPage } from './ShipmentsPage'
import { OperationalDashboard } from './OperationalDashboard'
import './styles.css'
import './compact-ui.css'
import './theme-ltft.css'

type CustomerForm = Omit<Customer, 'id' | 'createdAt' | 'updatedAt'>
type CustomerPage = { content: Customer[]; page: number; size: number; totalElements: number; totalPages: number; first: boolean; last: boolean }
type ServiceStatus = 'PENDING' | 'PAID' | 'ALL'

const customerApiUrl = apiUrl
const workforceApiUrl = apiUrl
const GENERIC_LOAD_ERROR = 'Não foi possível consultar a informação. Verifique as permissões de acesso.'
const GENERIC_SAVE_ERROR = 'Não foi possível confirmar a gravação. Consulte a lista; uma operação por confirmar não será reenviada.'
const emptyForm: CustomerForm = { customerCode:'', abbreviation:'', shippingName:'', agency:'LTFT', address:'', postalCode:'', locality:'', country:'PT', contactEmail:'', mobile:'', phone:'', billingCountry:'PT', vatNumber:'', billingLegalName:'', billingAddress:'', billingPostalCode:'', billingLocality:'', accountCode:'', billingReference:'', customerType:'COMPANY', responsibleName:'', billingEmail:'', defaultDocument:'INVOICE', exchangeRate:null, currency:'EUR', invoiceByPost:false, documentsByEmail:true, active:false }

function navigate(path: string) {
  window.history.pushState({}, '', path)
  window.dispatchEvent(new PopStateEvent('popstate'))
}

function Header({ auth, path }: { auth: AuthSession; path: string }) {
  const [theme, setTheme] = useState<'operacional' | 'compacta'>(() => {
    try { return localStorage.getItem('ltft-theme') === 'compacta' ? 'compacta' : 'operacional' } catch { return 'operacional' }
  })
  useEffect(() => {
    document.documentElement.dataset.ltftTheme = theme
    try { localStorage.setItem('ltft-theme', theme) } catch { /* a preferência continua disponível nesta sessão */ }
  }, [theme])
  const canViewEntities = auth.roles.some(role => role === 'ADMIN' || role === 'OPERATOR' || role === 'ACCOUNTING' || role === 'FRONT_DESK')
  const canViewPricing = auth.roles.some(role => role === 'ADMIN' || role === 'ACCOUNTING')
  const entitiesMenuRef = useRef<HTMLDivElement>(null)
  const entitiesMenuCloseTimer = useRef<number | undefined>(undefined)
  const [entitiesMenuOpen, setEntitiesMenuOpen] = useState(false)
  const [entitiesExpanded, setEntitiesExpanded] = useState(true)

  useEffect(() => () => window.clearTimeout(entitiesMenuCloseTimer.current), [])

  function openEntitiesMenu() {
    window.clearTimeout(entitiesMenuCloseTimer.current)
    setEntitiesMenuOpen(true)
  }

  function closeEntitiesMenu(delay = 0) {
    window.clearTimeout(entitiesMenuCloseTimer.current)
    entitiesMenuCloseTimer.current = window.setTimeout(() => setEntitiesMenuOpen(false), delay)
  }

  function goToPage(targetPath: string) {
    const menu = entitiesMenuRef.current
    closeEntitiesMenu()
    menu?.querySelector<HTMLElement>('.brand-trigger')?.focus()
    navigate(targetPath)
  }

  function isCurrentPage(targetPath: string) {
    return path === targetPath || path.startsWith(`${targetPath}/`)
  }

  function brandContent() {
    return <><span className="brand-mark">LTFT</span><span className="brand-copy"><strong>LTFT Comand Center</strong><small>Gestão comercial e financeira</small></span></>
  }

  return <header>
    <div className="header-left">
      {canViewEntities ? <div ref={entitiesMenuRef} className={`brand-entities-menu${entitiesMenuOpen ? ' is-open' : ''}`} onMouseEnter={openEntitiesMenu} onMouseLeave={() => closeEntitiesMenu(180)} onKeyDown={event => {
        if (event.key === 'Escape') {
          closeEntitiesMenu()
          entitiesMenuRef.current?.querySelector<HTMLElement>('.brand-trigger')?.focus()
        }
      }}>
        <button type="button" className="brand-trigger" aria-label="Abrir menu de navegação" aria-haspopup="menu" aria-expanded={entitiesMenuOpen} onClick={() => setEntitiesMenuOpen(open => !open)}>{brandContent()}<span className="brand-menu-arrow" aria-hidden="true" /></button>
        <nav className="entity-drawer" aria-label="Navegação principal">
          <div className="entity-drawer-head">
            <div><small>LTFT Comand Center</small><strong>Menu principal</strong></div>
            <button type="button" className="entity-drawer-close" aria-label="Fechar menu de navegação" onClick={() => closeEntitiesMenu()}>×</button>
          </div>
          <div className="entity-drawer-links">
            <p className="drawer-category-label">Operação</p>
            <button className={`drawer-page-link${isCurrentPage('/painel-operacional')?' is-active':''}`} aria-current={isCurrentPage('/painel-operacional')?'page':undefined} onClick={()=>goToPage('/painel-operacional')}>Painel operacional</button>
            <button className="drawer-page-link" aria-current={path==='/envios'?'page':undefined} onClick={()=>goToPage('/envios')}>Envios e Serviços</button>
            <button type="button" className={`drawer-section-toggle${entitiesExpanded ? ' is-expanded' : ''}`} aria-expanded={entitiesExpanded} aria-controls="entities-submenu" onClick={() => setEntitiesExpanded(expanded => !expanded)}><span>Entidades</span><span className="drawer-section-arrow" aria-hidden="true" /></button>
            <div id="entities-submenu" className="drawer-submenu" hidden={!entitiesExpanded}>
              <button className={isCurrentPage('/clientes') ? 'is-active' : ''} aria-current={isCurrentPage('/clientes') ? 'page' : undefined} onClick={() => goToPage('/clientes')}>Clientes</button>
              <button className={isCurrentPage('/entidades/destinatarios') ? 'is-active' : ''} aria-current={isCurrentPage('/entidades/destinatarios') ? 'page' : undefined} onClick={() => goToPage('/entidades/destinatarios')}>Destinatários</button>
              <button className={isCurrentPage('/entidades/pontos-pickup') ? 'is-active' : ''} aria-current={isCurrentPage('/entidades/pontos-pickup') ? 'page' : undefined} onClick={() => goToPage('/entidades/pontos-pickup')}>Pontos Pickup</button>
              {auth.roles.some(role => ['ADMIN', 'ACCOUNTING'].includes(role)) && <button className={isCurrentPage('/entidades/fornecedores') ? 'is-active' : ''} aria-current={isCurrentPage('/entidades/fornecedores') ? 'page' : undefined} onClick={() => goToPage('/entidades/fornecedores')}>Fornecedores</button>}
              {auth.roles.includes('ADMIN') && <button className={isCurrentPage('/entidades/colaboradores') ? 'is-active' : ''} aria-current={isCurrentPage('/entidades/colaboradores') ? 'page' : undefined} onClick={() => goToPage('/entidades/colaboradores')}>Colaboradores</button>}
            </div>
            {canViewEntities && <><p className="drawer-category-label">Configuração comercial</p><button className={`drawer-page-link${isCurrentPage('/configuracao/servicos') ? ' is-active' : ''}`} aria-current={isCurrentPage('/configuracao/servicos') ? 'page' : undefined} onClick={() => goToPage('/configuracao/servicos')}>Serviços</button><button className={`drawer-page-link${isCurrentPage('/billing/zones') ? ' is-active' : ''}`} aria-current={isCurrentPage('/billing/zones') ? 'page' : undefined} onClick={() => goToPage('/billing/zones')}>Zonas de faturação</button>{canViewPricing && <button className={`drawer-page-link${isCurrentPage('/configuracao/tabelas-precos') ? ' is-active' : ''}`} aria-current={isCurrentPage('/configuracao/tabelas-precos') ? 'page' : undefined} onClick={() => goToPage('/configuracao/tabelas-precos')}>Tabelas de preços</button>}</>}
            {canViewEntities && <button className={`drawer-page-link${isCurrentPage('/configuracao/taxas-adicionais') ? ' is-active' : ''}`} aria-current={isCurrentPage('/configuracao/taxas-adicionais') ? 'page' : undefined} onClick={() => goToPage('/configuracao/taxas-adicionais')}>Taxas adicionais</button>}
            {auth.roles.includes('ADMIN') && <><p className="drawer-category-label">Administração</p><button aria-label="Utilizadores" className={`drawer-page-link${isCurrentPage('/admin/utilizadores') ? ' is-active' : ''}`} aria-current={isCurrentPage('/admin/utilizadores') ? 'page' : undefined} onClick={() => goToPage('/admin/utilizadores')}>Utilizadores</button></>}
          </div>
        </nav>
      </div> : <button className="brand-button" onClick={() => navigate(auth.roles.includes('DRIVER')?'/painel-operacional':'/clientes')}>{brandContent()}</button>}
    </div>
    <details className="user-menu"><summary><strong>{auth.displayName}</strong><span className="menu-arrow" aria-hidden="true" /></summary><div className="user-dropdown"><div className="user-roles"><small>Perfis</small><span>{auth.roles.join(' · ')}</span></div><label className="theme-selector">Tema <select aria-label="Tema da aplicação" value={theme} onChange={event => setTheme(event.target.value as 'operacional' | 'compacta')}><option value="operacional">Operacional</option><option value="compacta">Compacta</option></select></label>{auth.roles.includes('ADMIN') && <button className="admin-menu-link" onClick={() => navigate('/admin/utilizadores')}>Gerir utilizadores</button>}<button onClick={() => void auth.logout()}>Terminar sessão</button></div></details>
  </header>
}

function AccountPage({ customer, auth, onBack, embedded = false }: { customer: Customer; auth: AuthSession; onBack: () => void; embedded?: boolean }) {
  const [status, setStatus] = useState<ServiceStatus>('PENDING')
  const [dateFrom, setDateFrom] = useState('')
  const [dateTo, setDateTo] = useState('')
  const [services, setServices] = useState<CustomerService[]>([])
  const [loading, setLoading] = useState(true)
  const [error, setError] = useState('')
  useEffect(() => {
    const controller = new AbortController()
    setLoading(true)
    setError('')
    void auth.fetch(`${apiUrl}/customers/${customer.id}/services`, { signal: controller.signal })
      .then(response => {
        if (!response.ok) throw new Error('load failed')
        return response.json() as Promise<CustomerService[]>
      })
      .then(result => setServices(result))
      .catch(exception => {
        if (exception instanceof DOMException && exception.name === 'AbortError') return
        setServices([])
        setError(GENERIC_LOAD_ERROR)
      })
      .finally(() => { if (!controller.signal.aborted) setLoading(false) })
    return () => controller.abort()
  }, [customer.id, auth])
  const filtered = useMemo(() => services.filter(service =>
    (status === 'ALL' || service.status === status) &&
    (!dateFrom || service.serviceDate >= dateFrom) &&
    (!dateTo || service.serviceDate <= dateTo),
  ), [services, status, dateFrom, dateTo])
  const pendingTotal = services.filter(service => service.status === 'PENDING').reduce((total, service) => total + service.amount, 0)

  return <div className={embedded ? 'account-page' : 'workspace-page account-page'}>
    {!embedded&&<button className="back-link" onClick={onBack}>← Voltar aos clientes</button>}
    <section className="account-hero">
      <div><p className="eyebrow">Conta do cliente</p><h1>{customer.shippingName}</h1><p>Cliente {customer.customerCode} · NIF {customer.vatNumber}</p></div>
      <div className="account-tools"><button data-ui-action="export" className="pdf-button" disabled={pendingTotal === 0} onClick={() => downloadPendingServicesPdf(customer, services)}>↓ Gerar resumo PDF</button><div className="balance"><span>Total por pagar</span><strong>{formatCurrency(pendingTotal)}</strong></div></div>
    </section>
    {!embedded&&<CustomerPricing auth={auth} customerId={customer.id}/>}
    <section className="panel">
      <div className="panel-title account-title"><div><h2>Serviços</h2><p>Consulte os serviços por pagar e o histórico de pagamentos.</p></div></div>
      <div className="filters">
        <label>Estado<select value={status} onChange={event => setStatus(event.target.value as ServiceStatus)}><option value="PENDING">Por pagar</option><option value="PAID">Pagos</option><option value="ALL">Todos</option></select></label>
        <label>Data inicial<input type="date" value={dateFrom} onInput={event => setDateFrom(event.currentTarget.value)} /></label>
        <label>Data final<input type="date" value={dateTo} onInput={event => setDateTo(event.currentTarget.value)} /></label>
        <button className="secondary clear-filter" onClick={() => { setStatus('PENDING'); setDateFrom(''); setDateTo('') }}>Limpar filtros</button>
      </div>
      {error && <p className="form-error" role="alert">{error}</p>}
      <p className="results-count">{loading ? 'A carregar serviços…' : `${filtered.length} ${filtered.length === 1 ? 'serviço encontrado' : 'serviços encontrados'}`}</p>
      {!loading && filtered.length === 0 ? <p className="empty">Não existem serviços para os filtros selecionados.</p> : !loading && <div className="table-wrap"><table><thead><tr><th>Serviço</th><th>Data</th><th>Vencimento</th><th>Valor</th><th>Estado</th></tr></thead><tbody>
        {filtered.map(service => <ServiceRow key={service.id} service={service} />)}
      </tbody></table></div>}
    </section>
  </div>
}

function ServiceRow({ service }: { service: CustomerService }) {
  return <tr><td><strong>{service.reference}</strong><small>{service.description}</small></td><td>{formatDate(service.serviceDate)}</td><td>{formatDate(service.dueDate)}</td><td className="money">{formatCurrency(service.amount)}</td><td><span className={service.status === 'PAID' ? 'badge active' : 'badge pending'}>{service.status === 'PAID' ? 'Pago' : 'Por pagar'}</span>{service.paidAt && <small>em {formatDate(service.paidAt)}</small>}</td></tr>
}

type CustomerHistoryEvent={actor:string;changedAt:string;changes:{field:string;before:string|null;after:string|null}[]}
function CustomerHistoryDialog({customer,auth,onClose}:{customer:Customer;auth:AuthSession;onClose:()=>void}){
  const [rows,setRows]=useState<CustomerHistoryEvent[]>([]),[loading,setLoading]=useState(true),[error,setError]=useState('')
  useEffect(()=>{const controller=new AbortController();void auth.fetch(`${apiUrl}/customers/${encodeURIComponent(customer.id)}/history`,{signal:controller.signal}).then(response=>{if(!response.ok)throw Error('Não foi possível consultar o histórico.');return response.json() as Promise<CustomerHistoryEvent[]>}).then(data=>{if(!controller.signal.aborted)setRows(data)}).catch(e=>{if(!controller.signal.aborted)setError(e.message)}).finally(()=>{if(!controller.signal.aborted)setLoading(false)});return()=>controller.abort()},[auth,customer.id])
  const labels:Record<string,string>={shippingName:'Designação',abbreviation:'Abreviatura',address:'Morada de recolha',postalCode:'Código postal de recolha',locality:'Localidade de recolha',country:'País de recolha',contactEmail:'E-mail de contacto',phone:'Telefone',mobile:'Telemóvel',vatNumber:'NIF',billingCountry:'País de faturação',billingLegalName:'Designação social',billingAddress:'Morada de faturação',billingPostalCode:'Código postal de faturação',billingLocality:'Localidade de faturação',billingEmail:'E-mail de faturação',active:'Estado ativo',responsibleName:'Responsável',accountCode:'Código contabilístico',billingReference:'Referência de faturação'}
  return <EditorDialog title={`Histórico de edições — ${customer.shippingName}`} onClose={onClose}><div className="customer-history">{loading&&<p role="status">A carregar histórico…</p>}{error&&<p role="alert" className="error">{error}</p>}{!loading&&!error&&!rows.length&&<p>Ainda não existem alterações registadas.</p>}{rows.map((event,i)=><section key={`${event.changedAt}-${i}`}><h3>{new Date(event.changedAt).toLocaleString('pt-PT')} · {event.actor}</h3><div className="table-wrap"><table><thead><tr><th>Campo</th><th>Antes</th><th>Depois</th></tr></thead><tbody>{event.changes.map((change,j)=><tr key={j}><td>{labels[change.field]??change.field}</td><td>{change.before??'—'}</td><td>{change.after??'—'}</td></tr>)}</tbody></table></div></section>)}</div></EditorDialog>
}

function CustomerSummary({customer,auth,canViewAccount}:{customer:Customer;auth:AuthSession;canViewAccount:boolean}) {
  const [services,setServices]=useState<CustomerService[]|null>(null)
  useEffect(()=>{
    setServices(null)
    if(!canViewAccount)return
    const controller=new AbortController()
    void auth.fetch(`${apiUrl}/customers/${customer.id}/services`,{signal:controller.signal})
      .then(response=>{if(!response.ok)throw new Error('load failed');return response.json() as Promise<CustomerService[]>})
      .then(rows=>{if(!controller.signal.aborted)setServices(rows)})
      .catch(()=>{if(!controller.signal.aborted)setServices(null)})
    return ()=>controller.abort()
  },[auth,customer.id,canViewAccount])
  const now=new Date(), month=`${now.getFullYear()}-${String(now.getMonth()+1).padStart(2,'0')}`
  const created=customer.createdAt ? new Date(customer.createdAt) : null
  return <header className="panel supplier-summary" aria-label="Resumo do cliente"><div className="supplier-summary-identity"><strong className="supplier-summary-name">{customer.shippingName || 'Cliente'}</strong><div className="supplier-summary-details"><span>Código: <strong>{customer.customerCode || '—'}</strong></span><span>Agência: <strong>{customer.agency || '—'}</strong></span><span>Cliente desde: <strong>{created&&!Number.isNaN(created.valueOf())?created.toLocaleDateString('pt-PT'):'Indisponível'}</strong></span></div></div>{canViewAccount&&<div className="customer-summary-indicators"><div><span>Total por pagar</span><strong>{services?formatCurrency(services.filter(service=>service.status==='PENDING').reduce((sum,service)=>sum+service.amount,0)):'Indisponível'}</strong></div><div><span>Serviços do mês corrente</span><strong>{services?services.filter(service=>service.serviceDate.startsWith(month)).length:'Indisponível'}</strong></div></div>}</header>
}

type CustomerRecipient = {code:string|null;designation:string;address:string;postalCode:string;locality:string;country:string;lastUsed:string;sourceKey:string;hidden:boolean;revision:number}
function CustomerAddresses({customer,auth}:{customer:Customer;auth:AuthSession}) {
  const [recipients,setRecipients]=useState<CustomerRecipient[]>([]),[loading,setLoading]=useState(true),[error,setError]=useState('')
  const [editing,setEditing]=useState<CustomerRecipient|null>(null),[busy,setBusy]=useState(false),[refresh,setRefresh]=useState(0)
  const canEdit=auth.roles.some(role=>['ADMIN','OPERATOR','FRONT_DESK'].includes(role))
  useEffect(()=>{const controller=new AbortController();setRecipients([]);setLoading(true);setError('')
    void auth.fetch(`${apiUrl}/shipments/customer/${encodeURIComponent(customer.id)}/recipients?includeHidden=true`,{signal:controller.signal})
      .then(response=>{if(!response.ok)throw new Error('load failed');return response.json() as Promise<CustomerRecipient[]>})
      .then(rows=>{if(!controller.signal.aborted)setRecipients(rows)})
      .catch(()=>{if(!controller.signal.aborted)setError('Não foi possível carregar as moradas dos destinatários.')})
      .finally(()=>{if(!controller.signal.aborted)setLoading(false)})
    return ()=>controller.abort()
  },[auth,customer.id,refresh])
  async function saveAddress(row:CustomerRecipient){if(busy)return;setBusy(true);setError('');try{const response=await auth.fetch(`${apiUrl}/shipments/customer/${encodeURIComponent(customer.id)}/recipients/${encodeURIComponent(row.sourceKey)}`,{method:'PUT',headers:{'Content-Type':'application/json'},body:JSON.stringify({designation:row.designation,address:row.address,postalCode:row.postalCode,locality:row.locality,country:row.country,hidden:row.hidden,revision:row.revision})});if(!response.ok)throw new Error(response.status===409?'A morada foi alterada. Atualize a lista antes de tentar novamente.':'Não foi possível guardar a morada. Confirme os dados e as permissões.');setEditing(null);setRefresh(value=>value+1)}catch(e){setError((e as Error).message||'Não foi possível guardar a morada.')}finally{setBusy(false)}}
  const addresses=[{type:'Recolha',address:customer.address,postalCode:customer.postalCode,locality:customer.locality,country:customer.country}, {type:'Faturação',address:customer.billingAddress,postalCode:customer.billingPostalCode,locality:customer.billingLocality,country:customer.billingCountry}]
  return <><div className="supplier-table"><table><thead><tr><th>Tipo</th><th>Designação</th><th>Morada</th><th>Código postal</th><th>Localidade</th><th>País</th><th>Última utilização</th><th>Estado / ações</th></tr></thead><tbody>{addresses.map(row=><tr key={row.type}><td>{row.type}</td><td>{customer.shippingName}</td><td>{row.address||'—'}</td><td>{row.postalCode||'—'}</td><td>{row.locality||'—'}</td><td>{row.country||'—'}</td><td>—</td><td>Dados gerais</td></tr>)}{recipients.map(row=><tr key={row.sourceKey}><td>Destinatário</td><td>{row.designation}</td><td>{row.address}</td><td>{row.postalCode}</td><td>{row.locality}</td><td>{row.country}</td><td>{formatDate(row.lastUsed)}</td><td>{row.hidden?'Oculta':'Visível'} {canEdit&&<><button type="button" className="secondary" disabled={busy} onClick={()=>setEditing({...row})}>Editar</button> <button type="button" className="secondary" disabled={busy} onClick={()=>void saveAddress({...row,hidden:!row.hidden})}>{row.hidden?'Mostrar':'Ocultar'}</button></>}</td></tr>)}</tbody></table></div>{loading&&<p role="status">A carregar destinatários…</p>}{error&&<p className="error" role="alert">{error}</p>}{editing&&<form className="customer-address-editor" onSubmit={event=>{event.preventDefault();void saveAddress(editing)}}><h3>Editar morada do destinatário</h3>{(['designation','address','postalCode','locality','country'] as const).map((field,index)=><label key={field}>{['Designação','Morada','Código postal','Localidade','País (ISO)'][index]}<input required maxLength={[200,500,20,120,2][index]} value={editing[field]} onChange={event=>setEditing({...editing,[field]:event.target.value})}/></label>)}<div><button disabled={busy} type="submit">{busy?'A guardar…':'Gravar'}</button> <button disabled={busy} type="button" className="secondary" onClick={()=>setEditing(null)}>Cancelar</button></div></form>}</>
}

function CustomersPage({ customers, loadCustomers, auth }: { customers: Customer[]; loadCustomers: (page: number, query: string, active: boolean | null) => Promise<CustomerPage>; auth: AuthSession }) {
  const [page, setPage] = useState(0)
  const [pageInfo, setPageInfo] = useState({ totalElements: 0, totalPages: 1, first: true, last: true })
  const [form, setForm] = useState<CustomerForm>(emptyForm)
  const [editingId, setEditingId] = useState<string | null>(null)
  const [formOpen, setFormOpen] = useState(() => new URLSearchParams(window.location.search).get('criar') === '1' && auth.roles.some(role => ['ADMIN','OPERATOR','FRONT_DESK'].includes(role)))
  const [customerTab, setCustomerTab] = useState<'general' | 'addresses' | 'pricing' | 'account' | 'agreements'>('general')
  const [historyCustomer,setHistoryCustomer]=useState<Customer|null>(null)
  const [error, setError] = useState('')
  const [loading, setLoading] = useState(false)
  const [search, setSearch] = useState('')
  const [statusFilter, setStatusFilter] = useState<'ALL' | 'ACTIVE' | 'INACTIVE'>('ALL')
  const [submitting, setSubmitting] = useState(false)
  const [pendingActionId, setPendingActionId] = useState<string | null>(null)
  const submittingRef = useRef(false)
  const pendingActionRef = useRef<string | null>(null)
  const loadSequence = useRef(0)
  const canManage = auth.roles.some(role => role === 'ADMIN' || role === 'OPERATOR' || role === 'FRONT_DESK')
  const canAdminister = auth.roles.includes('ADMIN')
  const canViewAccount = auth.roles.some(role => role === 'ADMIN' || role === 'ACCOUNTING')
  async function loadPage(targetPage: number) {
    const sequence = ++loadSequence.current
    setLoading(true)
    try {
      const active = statusFilter === 'ALL' ? null : statusFilter === 'ACTIVE'
      let result = await loadCustomers(targetPage, search, active)
      if (sequence !== loadSequence.current) return
      if (targetPage > 0 && result.content.length === 0 && result.totalElements > 0) {
        result = await loadCustomers(targetPage - 1, search, active)
        if (sequence !== loadSequence.current) return
      }
      setPage(result.page)
      setPageInfo({ totalElements: result.totalElements, totalPages: result.totalPages || 1, first: result.first, last: result.last })
      setError('')
    } catch {
      if (sequence !== loadSequence.current) return
      setError(GENERIC_LOAD_ERROR)
    }
    finally { if (sequence === loadSequence.current) setLoading(false) }
  }
  useEffect(() => { const timer = window.setTimeout(() => void loadPage(0), 300); return () => window.clearTimeout(timer) }, [search, statusFilter])

  function updateField<K extends keyof CustomerForm>(field: K, value: CustomerForm[K]) { setForm(current => ({ ...current, [field]: value })) }
  function closeForm() { if (submittingRef.current) return; setFormOpen(false); setEditingId(null); setForm(emptyForm); setError('') }
  function create() { setEditingId(null); setForm(emptyForm); setError(''); setFormOpen(true) }
  function edit(customer: Customer) { const { id, createdAt: _createdAt, updatedAt: _updatedAt, ...values } = customer; setEditingId(id); setForm(values); setCustomerTab('general'); setError(''); setFormOpen(true) }

  async function save(event: FormEvent) {
    event.preventDefault()
    if (submittingRef.current) return
    const targetPage = editingId ? page : 0
    submittingRef.current = true; setSubmitting(true); setError('')
    try {
      const response = await auth.fetch(`${customerApiUrl}/customers${editingId ? `/${editingId}` : ''}`, { method: editingId ? 'PUT' : 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(form) })
      if (!response.ok) { setError(GENERIC_SAVE_ERROR); return }
      setFormOpen(false); setEditingId(null); setForm(emptyForm); await loadPage(targetPage)
    } catch {
      setError(GENERIC_SAVE_ERROR)
    } finally { submittingRef.current = false; setSubmitting(false) }
  }

  async function toggleActive(customer: Customer) {
    if (pendingActionRef.current) return
    const action = customer.active ? 'inativar' : 'ativar'
    if (!window.confirm(`Pretende ${action} o cliente ${customer.shippingName}?`)) return
    pendingActionRef.current = customer.id; setPendingActionId(customer.id)
    setError('')
    try {
      const response = await auth.fetch(`${customerApiUrl}/customers/${encodeURIComponent(customer.id)}/status`, { method: 'PATCH', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ active: !customer.active }) })
      if (!response.ok) throw new Error('Customer status update failed')
      await loadPage(page)
    } catch { setError('Não foi possível alterar o estado do cliente. Tente novamente.') }
    finally { pendingActionRef.current = null; setPendingActionId(null) }
  }

  async function deleteCustomer(customer: Customer) {
    if (pendingActionRef.current) return
    if (!window.confirm(`Pretende eliminar definitivamente o cliente ${customer.shippingName}?`)) return
    pendingActionRef.current = customer.id; setPendingActionId(customer.id)
    setError('')
    try {
      const response = await auth.fetch(`${customerApiUrl}/customers/${encodeURIComponent(customer.id)}`, { method: 'DELETE' })
      if (!response.ok) throw new Error('Customer deletion failed')
      await loadPage(page)
    } catch { setError('Não foi possível eliminar o cliente. Tente novamente.') }
    finally { pendingActionRef.current = null; setPendingActionId(null) }
  }

  async function validateVat(request: VatValidationRequest): Promise<VatValidationResult> {
    let response: Response
    try {
      response = await auth.fetch(`${customerApiUrl}/vat-validations`, {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify(request),
        signal: AbortSignal.timeout(20_000),
      })
    } catch (exception) {
      if (exception instanceof Error && (exception.message.startsWith('OIDC ') || exception.message === 'Invalid OIDC callback')) {
        throw new Error('A sessão deixou de ser válida. Termine a sessão e volte a entrar.')
      }
      if (exception instanceof Error && (exception.name === 'TimeoutError' || exception.name === 'AbortError')) {
        throw new Error('O pedido de validação excedeu o tempo de espera. Tente novamente dentro de alguns instantes.')
      }
      throw new Error('Não foi possível contactar o serviço de validação de NIF.')
    }
    if (response.status === 401) throw new Error('A sessão deixou de ser válida. Termine a sessão e volte a entrar.')
    if (response.status === 403) throw new Error('O seu perfil não tem permissão para validar NIFs.')
    if (response.status >= 500) {
      const gatewayError = await response.clone().json().catch(() => null) as { message?: string; traceId?: string } | null
      if (gatewayError?.message?.includes('estado da sessão')) {
        throw new Error('Não foi possível confirmar a sessão no serviço de identidade. Tente novamente dentro de alguns instantes.')
      }
      throw new Error('O serviço de validação está temporariamente indisponível. Tente novamente.')
    }
    if (!response.ok) throw new Error(`Não foi possível validar o NIF (HTTP ${response.status}).`)
    return response.json() as Promise<VatValidationResult>
  }

  if (formOpen && editingId) return <main className="workspace-page customers-page customer-profile">
    <div className="customer-profile-heading"><h1 className="entity-list-title customers-heading">Clientes</h1><span>Entidades · Clientes</span></div>
    <div className="supplier-layout">
      <CustomerSummary customer={customers.find(customer=>customer.id===editingId) ?? {id:editingId,...form}} auth={auth} canViewAccount={canViewAccount}/>
      <aside className="panel"><button type="button" className="supplier-tab" aria-current={customerTab==='general'?'page':undefined} onClick={()=>setCustomerTab('general')}>Dados gerais</button><button type="button" className="supplier-tab" aria-current={customerTab==='addresses'?'page':undefined} onClick={()=>setCustomerTab('addresses')}>Moradas frequentes</button><button type="button" className="supplier-tab" aria-current={customerTab==='pricing'?'page':undefined} onClick={()=>setCustomerTab('pricing')}>Preços e taxas</button>{canViewAccount&&<button type="button" className="supplier-tab" aria-current={customerTab==='account'?'page':undefined} onClick={()=>setCustomerTab('account')}>Conta corrente</button>}{canViewAccount&&<button type="button" className="supplier-tab" aria-current={customerTab==='agreements'?'page':undefined} onClick={()=>setCustomerTab('agreements')}>Avenças mensais</button>}{['Contactos','Documentação','Departamentos/Subcontas','Acesso área cliente','Definições','Webservices'].map(label=><button type="button" className="supplier-tab" disabled key={label}>{label} <small>Por implementar</small></button>)}</aside>
      <section className="panel customer-profile-content">{customerTab==='general' ? <form className="customer-form" onSubmit={save}><fieldset disabled={!canManage} className="customer-profile-fields"><CustomerFormFields form={form} editing update={updateField} validateVat={validateVat}/></fieldset>{error&&<p className="error wide" role="alert">{error}</p>}<div className="actions wide"><button type="button" className="secondary" disabled={submitting} onClick={closeForm}>Voltar</button>{canManage&&<button type="submit" disabled={submitting}>{submitting?'A guardar…':'Gravar'}</button>}</div></form> : customerTab==='agreements' ? <CustomerAgreements customerId={editingId} auth={auth}/> : customerTab==='addresses' ? <CustomerAddresses customer={customers.find(customer=>customer.id===editingId) ?? {id:editingId,...form}} auth={auth}/> : customerTab==='pricing' ? <><CustomerPricing key={editingId} auth={auth} customerId={editingId}/><button type="button" className="secondary" onClick={closeForm}>Voltar aos clientes</button></> : <AccountPage customer={{id:editingId,...form}} auth={auth} onBack={closeForm} embedded/>}</section>
    </div>
  </main>

  return <main className="workspace-page customers-page">
    <h1 className="entity-list-title customers-heading">Clientes</h1>
    <section className="panel list-panel">
      <div className="entity-list-toolbar">
        <div className="entity-list-actions">{canManage && <button data-ui-action="create" onClick={create}>+ Novo</button>}</div><div className="entity-list-search"><label>Estado<select value={statusFilter} onChange={event => setStatusFilter(event.target.value as typeof statusFilter)}><option value="ALL">Todos</option><option value="ACTIVE">Ativos</option><option value="INACTIVE">Inativos</option></select></label><label>Código ou cliente<input value={search} onChange={event => setSearch(event.target.value)} placeholder="Pesquisar…" /></label></div>
      </div>
      {error && !formOpen && <p className="error">{error}</p>}
      {loading && customers.length === 0 ? <p>A carregar…</p> : customers.length === 0 ? (!error&&<p className="empty compact-empty">Não foram encontrados clientes.</p>) : <div className="table-wrap customer-table"><table><thead><tr><th>Código</th><th>Designação social</th><th>Contactos</th><th>Localidade</th><th>Agência</th><th>Estado</th><th>Ações</th></tr></thead><tbody>
        {customers.map(customer => { const canUseAdminActions = canAdminister; const pending = pendingActionId === customer.id; return <tr key={customer.id}><td><strong className="customer-code">{customer.customerCode}</strong><small>{customer.agency}</small></td><td><strong>{customer.shippingName}</strong><small>NIF: {customer.vatNumber}</small></td><td><span>{customer.mobile || customer.phone || '—'}</span><small>{customer.contactEmail || 'Sem email'}</small></td><td>{customer.locality || '—'}<small>{customer.country || '—'}</small></td><td>{customer.agency}</td><td><span className={customer.active ? 'status-dot active' : 'status-dot'} title={customer.active ? 'Ativo' : 'Inativo'} aria-label={customer.active ? 'Ativo' : 'Inativo'} /></td><td><div className="split-action"><button className="edit-main" disabled={pendingActionId !== null} onClick={() => edit(customer)}>{pending ? 'A processar…' : 'Consultar'}</button><details><summary aria-label={`Mais ações para ${customer.shippingName}`}><span className="action-arrow" aria-hidden="true" /></summary><div className="action-dropdown">{canViewAccount && <button disabled={pendingActionId !== null} onClick={() => navigate(`/clientes/${customer.id}/conta`)}>Conta</button>}<button disabled={!canUseAdminActions || pendingActionId !== null} onClick={() => void toggleActive(customer)}>{customer.active ? 'Inativar cliente' : 'Ativar cliente'}</button>{canAdminister&&<button disabled={pendingActionId!==null} onClick={()=>setHistoryCustomer(customer)}>Histórico de edições</button>}<hr/><button disabled>Autorização de débito direto <small>Em preparação</small></button><hr/><button className="delete-action" disabled={!canUseAdminActions || pendingActionId !== null} onClick={() => void deleteCustomer(customer)}>Eliminar</button></div></details></div></td></tr> })}
      </tbody></table></div>}
      <nav className="pagination" aria-label="Paginação de clientes"><span>Página {page + 1} de {Math.max(pageInfo.totalPages, 1)}</span><div><span>{customers.length} de {pageInfo.totalElements} clientes</span><button className="secondary" disabled={pageInfo.first} onClick={() => void loadPage(page - 1)}>Anterior</button><button className="secondary" disabled={pageInfo.last} onClick={() => void loadPage(page + 1)}>Seguinte</button></div></nav>
    </section>
    {historyCustomer&&<CustomerHistoryDialog customer={historyCustomer} auth={auth} onClose={()=>setHistoryCustomer(null)}/>}
    {formOpen && <div className="overlay" onMouseDown={event => { if (event.target === event.currentTarget) closeForm() }}><aside className="partial" role="dialog" aria-modal="true" aria-labelledby="customer-form-title"><div className="partial-head"><div><h2 id="customer-form-title">{editingId ? 'Editar cliente' : 'Novo cliente'}</h2><p>Campos obrigatórios demarcados com *</p></div><button className="close" disabled={submitting} onClick={closeForm} aria-label="Fechar">×</button></div>
      <form className="customer-form" onSubmit={save}><CustomerFormFields form={form} editing={Boolean(editingId)} update={updateField} validateVat={validateVat}/>{error && <p className="error wide">{error}</p>}<div className="actions wide"><button type="button" className="secondary" disabled={submitting} onClick={closeForm}>Cancelar</button><button type="submit" disabled={submitting}>{submitting ? 'A guardar…' : editingId ? 'Guardar alterações' : 'Aprovar e criar cliente'}</button></div></form>
      {editingId&&<CustomerPricing key={editingId} auth={auth} customerId={editingId}/>}
    </aside></div>}
  </main>
}

function App({ auth }: { auth: AuthSession }) {
  const [path, setPath] = useState(window.location.pathname)
  const [apiCustomers, setApiCustomers] = useState<Customer[]>([])
  const [accountProfiles, setAccountProfiles] = useState<AuditedReference[]>([])
  const [professionalCategories, setProfessionalCategories] = useState<AuditedReference[]>([])
  useEffect(() => { const update = () => setPath(window.location.pathname); window.addEventListener('popstate', update); return () => window.removeEventListener('popstate', update) }, [])
  useEffect(() => {
    if (!auth.roles.includes('ADMIN')) return
    const controller=new AbortController()
    void (async () => {
      try {
        const [profilesResponse, categoriesResponse] = await Promise.all([
          auth.fetch(`${workforceApiUrl}/reference-data/account-profiles`,{signal:controller.signal}),
          auth.fetch(`${workforceApiUrl}/reference-data/professional-categories`,{signal:controller.signal}),
        ])
        if (!profilesResponse.ok || !categoriesResponse.ok) throw new Error('reference load failed')
        if(controller.signal.aborted)return
        setAccountProfiles(await profilesResponse.json() as AuditedReference[])
        setProfessionalCategories(await categoriesResponse.json() as AuditedReference[])
      } catch {
        if(controller.signal.aborted)return
        setAccountProfiles([])
        setProfessionalCategories([])
      }
    })()
    return()=>controller.abort()
  }, [path])
  const customerRequest = useRef<AbortController | null>(null)
  useEffect(()=>()=>customerRequest.current?.abort(),[path])
  async function loadCustomers(page: number, query: string, active: boolean | null): Promise<CustomerPage> {
    customerRequest.current?.abort()
    const controller = new AbortController()
    customerRequest.current = controller
    try {
      const parameters = new URLSearchParams({ page: String(page), size: '50' })
      if (query.trim()) parameters.set('query', query.trim())
      if (active !== null) parameters.set('active', String(active))
      const response = await auth.fetch(`${customerApiUrl}/customers?${parameters}`, { signal: controller.signal })
      if (!response.ok) throw new Error(`Customer request failed with status ${response.status}`)
      const result = await response.json() as CustomerPage
      if (customerRequest.current === controller) setApiCustomers(result.content)
      return result
    } catch (error) {
      throw error
    }
  }
  const customers = apiCustomers
  const match = path.match(/^\/clientes\/([^/]+)\/conta$/)
  const accountCustomerId = match ? decodeURIComponent(match[1]) : null
  const customer = accountCustomerId ? customers.find(item => item.id === accountCustomerId) : undefined
  const canUseCustomerArea = auth.roles.some(role => role === 'ADMIN' || role === 'OPERATOR' || role === 'ACCOUNTING' || role === 'FRONT_DESK')
  const canUseDashboard = auth.roles.some(role => ['ADMIN','OPERATOR','ACCOUNTING','FRONT_DESK','DRIVER'].includes(role))
  useEffect(()=>{if(auth.roles.includes('DRIVER')&&path==='/clientes')navigate('/painel-operacional')},[auth,path])
  const canUseCustomerAccount = auth.roles.some(role => role === 'ADMIN' || role === 'ACCOUNTING')
  const isAdminUsers = path === '/admin/utilizadores' || path === '/admin/utilizadores/criar'
  const isRecipients = path === '/entidades/destinatarios'
  const isPickupPoints = path === '/entidades/pontos-pickup'
  const isSuppliers = path === '/entidades/fornecedores'
  const isCollaborators = path === '/entidades/colaboradores'
  const isCollaboratorCreate = path === '/entidades/colaboradores/create'
  const isAccountProfiles = path === '/admin/perfis'
  const isProfessionalCategories = path === '/entidades/colaboradores/categorias-profissionais'
  const isPricingPlans = path === '/configuracao/tabelas-precos'
  const isOperationalServices = path === '/configuracao/servicos'
  const operationalServiceMatch = path.match(/^\/configuracao\/servicos\/([^/]+)\/edit$/)
  const isOperationalServiceCreate = path === '/configuracao/servicos/create'
  const isServiceGroups = path === '/configuracao/grupos-servicos'
  const isAdditionalFees = path === '/configuracao/taxas-adicionais'
  const isBillingZones = path === '/billing/zones'
  const isCollaboratorArea = isCollaborators || isCollaboratorCreate || isAccountProfiles || isProfessionalCategories
  const isEntityPage = isRecipients || isPickupPoints || isSuppliers || isCollaboratorArea
  const entityContent = isRecipients ? <RecipientsPage auth={auth} /> : isPickupPoints ? <PickupPointsPage auth={auth} /> : isSuppliers ? <SuppliersPage auth={auth} /> : isAccountProfiles && auth.roles.includes('ADMIN') ? <ReferenceManagementPage auth={auth} endpoint="account-profiles" title="Gerir perfis de conta" trail={['Administração','Perfis de conta']} description="Catálogo de perfis disponível no registo de colaboradores. As permissões efetivas continuam a ser geridas no Keycloak." createTitle="Novo perfil" editTitle="Editar perfil" idHint="Ex.: DRIVER" items={accountProfiles} onChange={setAccountProfiles} onBack={() => navigate('/entidades/colaboradores/create')}/> : isProfessionalCategories && auth.roles.includes('ADMIN') ? <ReferenceManagementPage auth={auth} endpoint="professional-categories" title="Gerir categorias profissionais" trail={['Entidades','Colaboradores','Categorias profissionais']} description="Mantém as categorias profissionais sem eliminar o respetivo histórico de auditoria." createTitle="Nova categoria profissional" editTitle="Editar categoria profissional" idHint="Ex.: 7" items={professionalCategories} onChange={setProfessionalCategories} onBack={() => navigate('/entidades/colaboradores/create')}/> : isCollaboratorCreate && auth.roles.includes('ADMIN') ? <CollaboratorCreatePage auth={auth} onSaved={() => navigate('/entidades/colaboradores')} onCancel={() => navigate('/entidades/colaboradores')} accountProfiles={accountProfiles} professionalCategories={professionalCategories} onManageProfiles={() => navigate('/admin/perfis')} onManageCategories={() => navigate('/entidades/colaboradores/categorias-profissionais')}/> : isCollaborators && auth.roles.includes('ADMIN') ? <CollaboratorsPage auth={auth} profiles={accountProfiles} categories={professionalCategories} onCreate={() => navigate('/entidades/colaboradores/create')} /> : null
  const canViewPricing = auth.roles.some(role => role === 'ADMIN' || role === 'ACCOUNTING')
  const isCommercialCatalog = isOperationalServices || isOperationalServiceCreate || Boolean(operationalServiceMatch) || isServiceGroups || isBillingZones || isAdditionalFees
  const commercialContent = isAdditionalFees ? <AdditionalFeesPage auth={auth}/> : isOperationalServices ? <OperationalServicesPage auth={auth}/> : isOperationalServiceCreate ? <OperationalServiceEditorPage auth={auth}/> : operationalServiceMatch ? <OperationalServiceEditorPage auth={auth} id={decodeURIComponent(operationalServiceMatch[1])}/> : isServiceGroups ? <ServiceGroupsPage auth={auth}/> : isBillingZones ? <BillingZonesPage auth={auth}/> : null
  const commercialWritePage = isOperationalServiceCreate
  return <div className="app-shell"><Header auth={auth} path={path} />{path === '/painel-operacional' && canUseDashboard ? <OperationalDashboard auth={auth} onOpenShipment={id=>navigate(`/envios?envio=${encodeURIComponent(id)}`)}/> : path === '/envios' ? <ShipmentsPage auth={auth}/> : isAdminUsers && auth.roles.includes('ADMIN') ? <AdminUsersPage key={path} initialCreate={path === '/admin/utilizadores/criar'} auth={auth} onBack={() => navigate('/clientes')} /> : isPricingPlans && canViewPricing ? <PricingPlansPage auth={auth}/> : isCommercialCatalog && canUseCustomerArea && (!commercialWritePage || auth.roles.includes('ADMIN')) ? commercialContent : isAdminUsers || !canUseCustomerArea || (match && !canUseCustomerAccount) || (isCollaboratorArea && !auth.roles.includes('ADMIN')) || (isPricingPlans && !canViewPricing) || (isCommercialCatalog && commercialWritePage && !auth.roles.includes('ADMIN')) ? <main><section className="panel access-denied"><h1>Acesso não autorizado</h1><p>Não tem permissões para consultar esta área.</p></section></main> : isEntityPage ? entityContent : accountCustomerId ? <CustomerAccountRoute customerId={accountCustomerId} initialCustomer={customer} auth={auth} /> : <CustomersPage customers={apiCustomers} loadCustomers={loadCustomers} auth={auth} />}</div>
}

function CustomerAccountRoute({ customerId, initialCustomer, auth }: { customerId: string; initialCustomer?: Customer; auth: AuthSession }) {
  const [customer, setCustomer] = useState<Customer | null>(initialCustomer ?? null)
  const [loading, setLoading] = useState(!initialCustomer)
  const [error, setError] = useState('')

  useEffect(() => {
    if (initialCustomer?.id === customerId) {
      setCustomer(initialCustomer); setLoading(false); setError('')
      return
    }
    const controller = new AbortController()
    setLoading(true); setError('')
    void auth.fetch(`${customerApiUrl}/customers/${encodeURIComponent(customerId)}`, { signal: controller.signal })
      .then(response => {
        if (response.status === 404) return null
        if (!response.ok) throw new Error(`customer detail failed with ${response.status}`)
        return response.json() as Promise<Customer>
      })
      .then(result => setCustomer(result))
      .catch(exception => {
        if (exception instanceof DOMException && exception.name === 'AbortError') return
        setCustomer(null); setError(GENERIC_LOAD_ERROR)
      })
      .finally(() => { if (!controller.signal.aborted) setLoading(false) })
    return () => controller.abort()
  }, [auth, customerId, initialCustomer])

  if (loading) return <main className="workspace-page"><p>A carregar conta do cliente…</p></main>
  if (error) return <main className="workspace-page"><p className="error" role="alert">{error}</p><button className="secondary" onClick={() => navigate('/clientes')}>Voltar aos clientes</button></main>
  if (!customer) return <main className="workspace-page"><p className="empty">Cliente não encontrado.</p><button className="secondary" onClick={() => navigate('/clientes')}>Voltar aos clientes</button></main>
  return <AccountPage customer={customer} auth={auth} onBack={() => navigate('/clientes')} />
}

function formatCurrency(value: number) { return new Intl.NumberFormat('pt-PT', { style: 'currency', currency: 'EUR' }).format(value) }
function formatDate(value: string) { return new Intl.DateTimeFormat('pt-PT').format(new Date(`${value}T12:00:00`)) }
function LoginPage({ auth }: { auth: AuthSession }) {
  return <div className="login-page"><section className="login-card"><div className="login-logo"><img src={ltftLogoUrl} alt="LTFT — Transporte e Logística" /></div><h1>Comand Center</h1><button onClick={() => void auth.login()}>Login</button></section></div>
}

async function bootstrap() {
  const root = createRoot(document.getElementById('root')!)
  const renderSession = (auth: AuthSession) => root.render(<StrictMode>{auth.authenticated ? <><ReadRecoveryNotice/><App auth={auth} /></> : <LoginPage auth={auth} />}</StrictMode>)
  subscribeSession(renderSession)
  root.render(<div className="login-page"><p role="status">A recuperar sessão…</p></div>)
  try {
    const auth = await initializeAuth()
    renderSession(auth)
  } catch {
    root.render(<div className="login-page"><section className="login-card"><h1>Não foi possível recuperar a sessão</h1><p>Tente novamente.</p><button onClick={() => window.location.reload()}>Tentar novamente</button></section></div>)
  }
}

void bootstrap()
import './entity-toolbar.css'
import {ReadRecoveryNotice} from './ReadRecoveryNotice'
