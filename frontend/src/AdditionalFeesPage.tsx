import {useScopedAuth,useLatestRead} from './useScopedAuth'
import { useEffect, useRef, useState, type FormEvent } from 'react'
import type { AuthSession } from './auth'
import { apiUrl } from './api'
import { ContextualPageHeading } from './ContextualPageHeading'
import './additional-fees.css'

type Choice = { id: string; code: string; designation: string; active: boolean }
type PriceRule = { serviceId: string | null; supplier: string | null; supplierId?:string|null; billingZoneId: string | null; price: number | null; priceUnit: string; calculation: string; every: number; discount: number | null; discountUnit: string; basePrice: number | null; minPrice: number | null; maxPrice: number | null; vat: string }
type Condition = { field: string; operator: string; value: string }
type QuickMenu = { context: string; enabled: boolean; inputType: string; info: string }
type Configuration = { code: string; internalName: string; customerName: string; feeType: string; vat: string; active: boolean; displayOrder: number; priceRules: PriceRule[]; conditionMatch: string; conditions: Condition[]; shortName: string; billingArticle: string; quickMenus: QuickMenu[]; customerSpecificPrice: boolean; version?: number }
type Fee = { id: string; configuration: Configuration; version: number; createdAt: string; createdBy: string; updatedAt: string; updatedBy: string }
const types: Record<string,string> = { OVERSIZE:'Volume fora de norma', COD:'Cobrança / reembolso', FUEL:'Combustível', INSURANCE:'Seguro', RETURN:'Retorno', REMOTE_AREA:'Zona remota', OTHER:'Outros' }
const suppliers: Record<string,string> = { GLS_TAIPAS:'GLS Taipas', GLS_FAFE:'GLS Fafe' }
const vats: Record<string,string> = { AUTO:'Automático', VAT_23:'23%', VAT_13:'13%', VAT_6:'6%', ZERO:'0%', EXEMPT:'Isento' }
const calculations: Record<string,string> = { ENTERED_QUANTITY:'Quantidade inserida', SHIPMENT:'Expedição', VOLUME:'Volume', WEIGHT_KG:'Peso (kg)', CUBIC_METRE:'Metro cúbico', COD_AMOUNT:'Valor de cobrança' }
const fields: Record<string,string> = { WEIGHT_KG:'Peso (kg)', LONGEST_SIDE_CM:'Maior lado (cm)', VOLUME_COUNT:'Número de volumes', COD_AMOUNT:'Valor de cobrança (€)', DESTINATION_COUNTRY:'País de destino (ISO)', DESTINATION_ZONE:'Zona de destino' }
const operators: Record<string,string> = { EQ:'=', NE:'≠', GT:'>', GE:'≥', LT:'<', LE:'≤' }
const contexts: Record<string,string> = { SHIPMENTS:'Janela de envios', COLLECTIONS:'Janela de recolhas', CUSTOMER_AREA:'Área de cliente' }
const options = (values: Record<string,string>) => Object.entries(values).map(([id,label]) => <option key={id} value={id}>{label}</option>)
const emptyRule = (): PriceRule => ({ serviceId:null, supplier:null, billingZoneId:null, price:null, priceUnit:'EUR', calculation:'SHIPMENT', every:1, discount:null, discountUnit:'EUR', basePrice:null, minPrice:null, maxPrice:null, vat:'AUTO' })
const emptyConfiguration = (fuel: boolean): Configuration => ({ code:'', internalName:'', customerName:'', feeType:fuel?'FUEL':'OTHER', vat:'AUTO', active:true, displayOrder:0, priceRules:[emptyRule()], conditionMatch:'ALL', conditions:[], shortName:'', billingArticle:'', quickMenus:Object.keys(contexts).map(context => ({ context, enabled:false, inputType:'CHECKBOX', info:'' })), customerSpecificPrice:false })
async function request<T>(auth: AuthSession, path: string, init?: RequestInit): Promise<T> {
  const response = await auth.fetch(`${apiUrl}${path}`, init)
  if (!response.ok) {
    const messages: Record<number,string> = { 401:'A sessão expirou. Volte a iniciar sessão.', 403:'Não tem permissão para alterar taxas.', 409:'Código já utilizado ou registo alterado por outro utilizador. Atualize a lista antes de editar novamente.', 422:'Confirme as regras: seleções válidas e ativas, combinações não repetidas, mínimo ≤ máximo e desconto percentual até 100%.', 400:'Confirme os campos obrigatórios e os valores introduzidos.' }
    throw new Error(messages[response.status] ?? 'Não foi possível concluir o pedido. Tente novamente.')
  }
  return response.json()
}

export function AdditionalFeesPage({auth:sourceAuth}: {auth: AuthSession}) {
  const auth=useScopedAuth(sourceAuth)
  const [items,setItems] = useState<Fee[]>([]), [services,setServices] = useState<Choice[]>([]), [zones,setZones] = useState<Choice[]>([])
  const [loading,setLoading] = useState(true), [error,setError] = useState(''), [query,setQuery] = useState(''), [type,setType] = useState(''), [fuel,setFuel] = useState(false), [sort,setSort] = useState('ORDER')
  const [editor,setEditor] = useState<Fee | 'NEW' | null>(null)
  const canManage = auth.roles.includes('ADMIN')
  const beginRead=useLatestRead()
  async function load() {
    const signal=beginRead()
    setLoading(true); setError('')
    try {
      const [fees,availableServices,availableZones] = await Promise.all([request<Fee[]>(auth,'/additional-fees',{signal}), request<Choice[]>(auth,'/operational-services',{signal}), request<Choice[]>(auth,'/billing/zones',{signal})])
      if(!signal.aborted){setItems(fees);setServices(availableServices);setZones(availableZones);setError('')}
    } catch (e) { if(!signal.aborted)setError((e as Error).message) } finally { if(!signal.aborted)setLoading(false) }
  }
  useEffect(() => { void load() }, [])
  const serviceName = (id: string | null) => id ? services.find(s=>s.id===id)?.designation ?? 'Serviço indisponível' : 'Todos os serviços'
  const zoneName = (id: string | null) => id ? zones.find(z=>z.id===id)?.designation ?? 'Zona indisponível' : 'Todas as zonas'
  const visible = items.filter(({configuration:c}) => (fuel ? c.feeType==='FUEL' : c.feeType!=='FUEL') && (!type || c.feeType===type) && `${c.code} ${c.internalName} ${c.customerName}`.toLocaleLowerCase('pt').includes(query.toLocaleLowerCase('pt')))
    .sort((a,b) => sort==='NAME' ? a.configuration.internalName.localeCompare(b.configuration.internalName,'pt') : a.configuration.displayOrder-b.configuration.displayOrder || a.configuration.code.localeCompare(b.configuration.code))
  return <main className="workspace-page fees-page">
    <ContextualPageHeading title="Taxas adicionais" trail={['Configuração comercial','Taxas adicionais']}/>
    <section className="panel">
      <div className="fee-tabs"><button aria-pressed={!fuel} onClick={()=>{setFuel(false);setType('')}}>Taxas gerais</button><button aria-pressed={fuel} onClick={()=>{setFuel(true);setType('')}}>Taxas de combustível</button></div>
      <div className="fee-toolbar">
        {canManage && <button disabled={loading || Boolean(error)} data-ui-action="create" onClick={()=>setEditor('NEW')}>+ Novo</button>}
        {!fuel && <label>Tipo<select value={type} onChange={e=>setType(e.target.value)}><option value="">Todos</option>{options(Object.fromEntries(Object.entries(types).filter(([key])=>key!=='FUEL')))}</select></label>}
        <label>Ordenar por<select value={sort} onChange={e=>setSort(e.target.value)}><option value="ORDER">Ordem configurada</option><option value="NAME">Designação</option></select></label>
        <label className="fee-search">Pesquisar<input type="search" placeholder="Código ou designação" value={query} onChange={e=>setQuery(e.target.value)}/></label>
        <button className="secondary" disabled={loading} onClick={()=>void load()}>Atualizar</button>
      </div>
      {error && <p className="error" role="alert">{error}</p>}
      {loading&&!items.length ? <p role="status">A carregar taxas…</p> : !error && <>
        <div className="fee-table-scroll"><table><thead><tr><th>Código</th><th>Designação</th><th>Tipo de taxa</th><th>Preços e aplicação</th><th>Regras automáticas</th><th>Configurações</th><th>Ordem</th><th>Ações</th></tr></thead><tbody>
          {visible.map(fee=>{const c=fee.configuration; return <tr key={fee.id}>
            <td>{c.code}</td><td><strong>{c.internalName}</strong><small>{c.customerName}</small><span className={`badge ${c.active?'active':''}`}>{c.active?'Ativa':'Inativa'}</span></td><td>{types[c.feeType]}</td>
            <td>{c.priceRules.slice(0,3).map((r,i)=><div className="fee-price-summary" key={i}><strong>{r.price?.toLocaleString('pt-PT')??'Sem preço'} {r.priceUnit==='EUR'?'€':'%'}</strong><small>{serviceName(r.serviceId)} · {r.supplierId?'Transportador específico':r.supplier?suppliers[r.supplier]:'Todos os fornecedores'} · {zoneName(r.billingZoneId)}</small></div>)}{c.priceRules.length>3 && <small>+{c.priceRules.length-3} regras</small>}</td>
            <td>{c.conditions.length ? <><small>{c.conditionMatch==='ALL'?'Todas as condições':'Qualquer condição'}</small>{c.conditions.map((r,i)=><div key={i}>{fields[r.field]} {operators[r.operator]} {r.field==='DESTINATION_ZONE'?zoneName(r.value):r.value}</div>)}</> : 'Automática na tabela associada'}</td>
            <td>{c.customerSpecificPrice && <div>Preço por cliente</div>}{c.quickMenus.filter(m=>m.enabled).map(m=><small key={m.context}>{contexts[m.context]}</small>)}</td><td>{c.displayOrder}</td>
            <td><button className="secondary" onClick={()=>setEditor(fee)}>{canManage?'Editar':'Consultar'}</button></td>
          </tr>})}
        </tbody></table></div>
        {!visible.length && <p className="fee-empty">Não existem taxas para os filtros selecionados.</p>}
      </>}
    </section>
    {editor && <FeeEditor auth={auth} fee={editor==='NEW'?null:editor} fuel={fuel} services={services} zones={zones} readOnly={!canManage} onClose={()=>setEditor(null)} onSaved={()=>{setEditor(null);void load()}}/>}
  </main>
}

function FeeEditor({auth,fee,fuel,services,zones,readOnly,onClose,onSaved}: {auth:AuthSession;fee:Fee|null;fuel:boolean;services:Choice[];zones:Choice[];readOnly:boolean;onClose:()=>void;onSaved:()=>void}) {
  const [form,setForm] = useState<Configuration>(()=>fee?structuredClone({...fee.configuration,version:fee.version}):emptyConfiguration(fuel))
  const [tab,setTab] = useState('PRICES'), [error,setError] = useState(''), [saving,setSaving] = useState(false)
  const dialog = useRef<HTMLDialogElement>(null)
  const [carriers,setCarriers]=useState<{id:string;designation:string}[]>([])
  useEffect(()=>{const c=new AbortController();void request<{id:string;designation:string}[]>(auth,'/operational-services/carriers',{signal:c.signal}).then(rows=>{if(!c.signal.aborted)setCarriers(rows)}).catch(()=>{if(!c.signal.aborted)setError('Não foi possível carregar os transportadores.')});return()=>c.abort()},[auth])
  useEffect(()=>{dialog.current?.showModal()},[])
  function change<K extends keyof Configuration>(key:K,value:Configuration[K]) { setForm(previous=>({...previous,[key]:value})) }
  function rule(index:number,patch:Partial<PriceRule>) { change('priceRules',form.priceRules.map((r,i)=>i===index?{...r,...patch}:r)) }
  function condition(index:number,patch:Partial<Condition>) { change('conditions',form.conditions.map((r,i)=>i===index?{...r,...patch}:r)) }
  function quick(index:number,patch:Partial<QuickMenu>) { change('quickMenus',form.quickMenus.map((r,i)=>i===index?{...r,...patch}:r)) }
  function choices(items:Choice[]) { return items.map(item=><option key={item.id} value={item.id} disabled={!item.active}>{item.code} — {item.designation}{!item.active?' (inativo)':''}</option>) }
  async function save(e:FormEvent) {
    e.preventDefault(); if(readOnly || saving) return
    if(!form.code.trim() || !form.internalName.trim() || !form.customerName.trim()) {setTab('PRICES');setError('Preencha o código e as duas designações.');return}
    setSaving(true);setError('')
    try { await request(auth,fee?`/additional-fees/${fee.id}`:'/additional-fees',{method:fee?'PUT':'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify(form)});onSaved() }
    catch(e) {setError((e as Error).message)} finally {setSaving(false)}
  }
  return <dialog ref={dialog} className="fee-dialog" aria-labelledby="fee-editor-title" onCancel={e=>{e.preventDefault();if(!saving)onClose()}}>
    <form onSubmit={save} noValidate>
      <div className="fee-dialog-heading"><h2 id="fee-editor-title">{fee?(readOnly?'Consultar taxa adicional':'Editar taxa adicional'):'Adicionar taxa adicional'}</h2><button type="button" className="secondary" aria-label="Fechar" disabled={saving} onClick={onClose}>×</button></div>
      <div className="fee-tabs"><button type="button" aria-pressed={tab==='PRICES'} onClick={()=>setTab('PRICES')}>Configurar preços</button><button type="button" aria-pressed={tab==='AUTO'} onClick={()=>setTab('AUTO')}>Ativação automática e personalização</button></div>
      <div className="fee-dialog-body">
        {error && <p className="error" role="alert">{error}</p>}
        <p className="fee-hint">Associe a taxa à tabela de preços e defina a vigência. É aplicada automaticamente aos novos cálculos; os envios existentes não são alterados. Percentagens sobre transporte antes de taxas; unidades cobradas por blocos arredondados por excesso.</p>
        <fieldset disabled={readOnly || saving}>
          <section hidden={tab!=='PRICES'}>
            <div className="fee-identity">
              <label>Código *<input maxLength={40} pattern="[A-Za-z0-9_-]+" required value={form.code} onChange={e=>change('code',e.target.value.toUpperCase())}/></label>
              <label>Designação interna *<input maxLength={200} required value={form.internalName} onChange={e=>change('internalName',e.target.value)}/></label>
              <label>Designação para clientes *<input maxLength={200} required value={form.customerName} onChange={e=>change('customerName',e.target.value)}/></label>
              <label>Tipo de taxa *<select value={form.feeType} onChange={e=>change('feeType',e.target.value)}>{options(types)}</select></label>
              <label>Forçar IVA<select value={form.vat} onChange={e=>change('vat',e.target.value)}>{options(vats)}</select></label>
            </div>
            <h3>Regras de cálculo de preço</h3>
            <p className="fee-hint">“Todos” inclui registos futuros. Pode combinar regras gerais e específicas; evite repetir a mesma combinação.</p>
            <div className="fee-table-scroll"><table className="fee-rules"><thead><tr>{['Serviço','Fornecedor','Zona de faturação','Preço','Aplica cálculo','A cada','Desconto','Preço base','Preço mín.','Preço máx.','IVA',''].map((title,i)=><th key={i}>{title}</th>)}</tr></thead><tbody>
              {form.priceRules.map((r,i)=><tr key={i}>
                <td><select aria-label={`Serviço da regra ${i+1}`} value={r.serviceId??''} onChange={e=>rule(i,{serviceId:e.target.value||null})}><option value="">Todos os serviços</option>{choices(services)}</select></td>
                <td><select aria-label={`Fornecedor da regra ${i+1}`} value={r.supplierId??r.supplier??''} onChange={e=>rule(i,{supplier:null,supplierId:e.target.value||null})}><option value="">Todos os fornecedores</option>{r.supplier&&<option value={r.supplier} disabled>{suppliers[r.supplier]} (legado — selecione um fornecedor)</option>}{carriers.map(c=><option key={c.id} value={c.id}>{c.designation}</option>)}</select></td>
                <td><select aria-label={`Zona da regra ${i+1}`} value={r.billingZoneId??''} onChange={e=>rule(i,{billingZoneId:e.target.value||null})}><option value="">Todas as zonas</option>{choices(zones)}</select></td>
                <td><div className="fee-unit"><input aria-label={`Preço da regra ${i+1}`} type="number" min="0" step="0.0001" value={r.price??''} onChange={e=>rule(i,{price:e.target.value===''?null:Number(e.target.value)})}/><select aria-label={`Unidade do preço ${i+1}`} value={r.priceUnit} onChange={e=>rule(i,{priceUnit:e.target.value})}>{options({EUR:'€',PERCENT:'%'})}</select></div></td>
                <td><select aria-label={`Cálculo da regra ${i+1}`} value={r.calculation} onChange={e=>rule(i,{calculation:e.target.value})}>{options(calculations)}</select></td>
                <td><input aria-label={`A cada, regra ${i+1}`} type="number" min="0.0001" step="0.0001" value={r.every} onChange={e=>rule(i,{every:Number(e.target.value)})}/></td>
                <td><div className="fee-unit"><input aria-label={`Desconto da regra ${i+1}`} type="number" min="0" step="0.0001" value={r.discount??''} onChange={e=>rule(i,{discount:e.target.value===''?null:Number(e.target.value)})}/><select aria-label={`Unidade do desconto ${i+1}`} value={r.discountUnit} onChange={e=>rule(i,{discountUnit:e.target.value})}>{options({EUR:'€',PERCENT:'%'})}</select></div></td>
                {(['basePrice','minPrice','maxPrice'] as const).map(key=><td key={key}><input aria-label={`${{basePrice:'Preço base',minPrice:'Preço mínimo',maxPrice:'Preço máximo'}[key]} da regra ${i+1}`} type="number" min="0" step="0.0001" value={r[key]??''} onChange={e=>rule(i,{[key]:e.target.value===''?null:Number(e.target.value)})}/></td>)}
                <td><select aria-label={`IVA da regra ${i+1}`} value={r.vat} onChange={e=>rule(i,{vat:e.target.value})}>{options(vats)}</select></td>
                <td><button type="button" className="danger-link" aria-label={`Remover regra ${i+1}`} disabled={form.priceRules.length===1} onClick={()=>change('priceRules',form.priceRules.filter((_,index)=>index!==i))}>×</button></td>
              </tr>)}
            </tbody></table></div>
            <button type="button" className="secondary" disabled={form.priceRules.length>=100} data-ui-action="create" onClick={()=>change('priceRules',[...form.priceRules,emptyRule()])}>+ Adicionar linha</button>
          </section>
          <section hidden={tab!=='AUTO'} className="fee-automation">
            <div><h3>Ativar esta taxa automaticamente quando…</h3>
              <label>Combinação das condições<select value={form.conditionMatch} onChange={e=>change('conditionMatch',e.target.value)}>{options({ALL:'Todas se verificam (E)',ANY:'Pelo menos uma se verifica (OU)'})}</select></label>
              {!form.conditions.length && <p className="fee-hint">Sem condições: aplica-se automaticamente à tabela associada enquanto estiver em vigor.</p>}
              {form.conditions.map((r,i)=><div className="fee-condition" key={i}>
                <select aria-label={`Campo da condição ${i+1}`} value={r.field} onChange={e=>condition(i,{field:e.target.value,operator:'EQ',value:''})}>{options(fields)}</select>
                <select aria-label={`Operador da condição ${i+1}`} value={r.operator} onChange={e=>condition(i,{operator:e.target.value})}>{options(r.field.startsWith('DESTINATION')?{EQ:'=',NE:'≠'}:operators)}</select>
                {r.field==='DESTINATION_ZONE'?<select aria-label={`Valor da condição ${i+1}`} value={r.value} onChange={e=>condition(i,{value:e.target.value})}><option value="">Selecionar zona…</option>{choices(zones)}</select>:<input aria-label={`Valor da condição ${i+1}`} type={r.field==='DESTINATION_COUNTRY'?'text':'number'} min="0" step="0.0001" maxLength={r.field==='DESTINATION_COUNTRY'?2:120} placeholder={r.field==='DESTINATION_COUNTRY'?'PT':'Valor'} value={r.value} onChange={e=>condition(i,{value:r.field==='DESTINATION_COUNTRY'?e.target.value.toUpperCase():e.target.value})}/>}
                <button type="button" className="danger-link" aria-label={`Remover condição ${i+1}`} onClick={()=>change('conditions',form.conditions.filter((_,index)=>index!==i))}>×</button>
              </div>)}
              <button type="button" className="secondary" disabled={form.conditions.length>=30} data-ui-action="create" onClick={()=>change('conditions',[...form.conditions,{field:'WEIGHT_KG',operator:'GT',value:''}])}>+ Adicionar condição</button>
            </div>
            <div><div className="fee-custom-fields"><label>Designação curta<input maxLength={60} value={form.shortName??''} onChange={e=>change('shortName',e.target.value)}/></label><label>Artigo de faturação<input maxLength={120} placeholder="Referência opcional" value={form.billingArticle??''} onChange={e=>change('billingArticle',e.target.value)}/></label></div>
              <h3>Configurar menus de escolha rápida</h3>
              <div className="fee-table-scroll"><table><thead><tr><th>Local</th><th>Ativo</th><th>Tipo de caixa</th><th>Texto informativo</th></tr></thead><tbody>{form.quickMenus.map((m,i)=><tr key={m.context}><td>{contexts[m.context]}</td><td><input aria-label={`Ativar ${contexts[m.context]}`} type="checkbox" checked={m.enabled} onChange={e=>quick(i,{enabled:e.target.checked})}/></td><td><select aria-label={`Tipo em ${contexts[m.context]}`} value={m.inputType} onChange={e=>quick(i,{inputType:e.target.value})}>{options({CHECKBOX:'Ativo / inativo',QUANTITY:'Quantidade'})}</select></td><td><input aria-label={`Texto em ${contexts[m.context]}`} maxLength={120} value={m.info??''} onChange={e=>quick(i,{info:e.target.value})}/></td></tr>)}</tbody></table></div>
              <label className="fee-check"><input type="checkbox" checked={form.customerSpecificPrice} onChange={e=>change('customerSpecificPrice',e.target.checked)}/>Permitir personalizar o preço para cada cliente</label>
              <p className="fee-hint">Os menus e os preços específicos ficam configurados para integração futura nos respetivos fluxos.</p>
            </div>
          </section>
          <div className="fee-state"><label className="fee-check"><input type="checkbox" checked={form.active} onChange={e=>change('active',e.target.checked)}/>Taxa ativa</label><label>Ordem<input type="number" min="0" max="99999" value={form.displayOrder} onChange={e=>change('displayOrder',Number(e.target.value))}/></label></div>
        </fieldset>
        {fee && <p className="fee-hint">Criada por {fee.createdBy} em {new Date(fee.createdAt).toLocaleString('pt-PT')} · Alterada por {fee.updatedBy} em {new Date(fee.updatedAt).toLocaleString('pt-PT')}</p>}
      </div>
      <div className="fee-footer"><button type="button" className="secondary" disabled={saving} onClick={onClose}>Fechar</button>{!readOnly && <button type="submit" disabled={saving}>{saving?'A guardar…':'Gravar'}</button>}</div>
    </form>
  </dialog>
}
