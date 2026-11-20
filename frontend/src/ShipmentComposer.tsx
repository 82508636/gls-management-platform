import { useEffect, useState, useMemo, useRef, type FormEvent } from 'react'
import {cargoInput,type Goods} from './shipmentWeight'
import type { AuthSession } from './auth'
import { CustomerPicker, EditorDialog, requestJson, today, type CustomerOption } from './ShipmentForms'
import './shipment-composer.css'
import {pricingJson,type AssignedTable} from './CustomerPricing'
import {apiUrl} from './api'
import {shipmentDetails} from './shipmentDetails'
import type {ShipmentEdit} from './shipmentEdit'
import {invalidPostalFormat,postalLookupSupported,prefixMessage,type PrefixValidation} from './postalPrefix'

const tabs=['Expedição','Mercadoria','Despesas','Preços e Taxas'] as const
type Service={id:string;code:string;designation:string;active:boolean}
type Quote={planId:string;planCode:string;planVersion:number;basePrice:number;fuelSurcharge:number;subtotal:number;vat:number;total:number;currency:string;actualWeightKg:number;volumetricWeightKg:number;chargeableWeightKg:number;breakdown?:{bracketLimitKg:number;bracketPrice:number;additionalBlocks:number;additionalUnitPrice:number|null;additionalWeightPrice:number;feeId:string|null;feeCode:string|null;feeName:string|null;feeAmount:number;transportVatPercent:number;feeVatPercent:number|null;transportVat:number;feeVat:number}}
type Supplier={id:string;data:{shortName:string;active:boolean;carrier:boolean}}
type FrequentRecipient={code:string|null;designation:string;address:string;postalCode:string;locality:string;country:string;lastUsed:string}
const emptyGoods=(id:number):Goods=>({id,quantity:'1',packaging:'',description:'',length:'',width:'',height:'',weight:''})
function Field({label,type='text',value,onChange}:{label:string;type?:string;value?:string;onChange?:(value:string)=>void}){return <label>{label}<input name={label} type={type} defaultValue={value} onChange={e=>onChange?.(e.target.value)} min={type==='number'?'0':undefined} step={type==='number'?'any':undefined}/></label>}
function Place({title,customer,onDestination,postalMessage}:{title:string;customer?:CustomerOption|null;onDestination?:(key:'country'|'postalCode',value:string)=>void;postalMessage?:string}){return <section className="composer-place" aria-label={title}><h3>{title}</h3><div className="composer-grid">
  <Field label="P. contacto" value={customer?.contactName??''}/><Field label="NIF"/><div className="composer-wide"><Field label="Entidade" value={customer?.shippingName??''}/></div><div className="composer-wide"><Field label="Morada" value={customer?.address??''}/></div>
  <Field label="Código postal" value={customer?.postalCode??''} onChange={value=>onDestination?.('postalCode',value)}/><Field label="Localidade" value={customer?.locality??''}/><Field label="País (ISO)" value={customer?.country??'PT'} onChange={value=>onDestination?.('country',value)}/><Field label="Telefone" value={customer?.phone||customer?.mobile||''}/>
  <label>Centro operacional<input value="LTFT" readOnly/></label>
</div>{postalMessage&&<p className="composer-postal-message" role="status">{postalMessage}</p>}</section>}
export function ShipmentCreate({auth,onClose,onSaved,edit,collection}:{auth:AuthSession;onClose:()=>void;onSaved:()=>void;edit?:ShipmentEdit;collection?:{id?:string;version?:number;number?:string}}){
  const initial=edit?.editRequest, details=initial?.formDetails
  const formRef=useRef<HTMLFormElement>(null)
  const restoreService=useRef(initial?.routeCode)
  const [saving,setSaving]=useState(false),[uncertain,setUncertain]=useState(false),[recalculate,setRecalculate]=useState(0)
  const savingRef=useRef(false)
  const [tab,setTab]=useState<typeof tabs[number]>('Expedição'),[dirty,setDirty]=useState(false)
  const [notifyEmail,setNotifyEmail]=useState(!!details?.notificationEmail),[notifySms,setNotifySms]=useState(!!details?.notificationPhone),[notificationEmail,setNotificationEmail]=useState(details?.notificationEmail??''),[notificationPhone,setNotificationPhone]=useState(details?.notificationPhone??'')
  const [customer,setCustomer]=useState<CustomerOption|null>(initial&&edit?{id:initial.customerId,customerCode:edit.customerCode,shippingName:edit.customerName}:null),[services,setServices]=useState<Service[]>([]),[suppliers,setSuppliers]=useState<Supplier[]>([]),[error,setError]=useState('')
  const [frequentRecipients,setFrequentRecipients]=useState<FrequentRecipient[]>([]),[frequentError,setFrequentError]=useState('')
  const [goods,setGoods]=useState<Goods[]>(details?.goods.length?details.goods.map((g,i)=>({id:i+1,description:g.description,quantity:String(g.piece.quantity),packaging:({BOX:'Caixa',DOCUMENT:'Documento',PALLET:'Palete'} as Record<string,string>)[g.piece.packageType??'']??'',weight:String(g.piece.weightKg),length:String(g.piece.lengthCm??''),width:String(g.piece.widthCm??''),height:String(g.piece.heightCm??'')})):[emptyGoods(1)]),[expenses,setExpenses]=useState<number[]>(details?.expenses.length?details.expenses.map((_,i)=>i+1):[1]),[nextId,setNextId]=useState(Math.max(details?.goods.length??1,details?.expenses.length??1)+1)
  const [destination,setDestination]=useState({country:details?.delivery.country??'PT',postalCode:details?.delivery.postalCode??''}),[serviceId,setServiceId]=useState(''),[serviceLoading,setServiceLoading]=useState(false),[serviceError,setServiceError]=useState('')
  const [postalMessage,setPostalMessage]=useState('')
  useEffect(()=>{
    setPostalMessage('')
    const country=destination.country.trim().toUpperCase(),postalCode=destination.postalCode.trim()
    if(!postalCode||!postalLookupSupported(country))return
    const controller=new AbortController()
    const timer=setTimeout(()=>{
      const params=new URLSearchParams({country,postalCode})
      void requestJson<PrefixValidation>(auth,'/billing/zones/postal-prefix-validation?'+params,{signal:controller.signal})
        .then(result=>{if(!controller.signal.aborted)setPostalMessage(prefixMessage(result))})
        .catch(()=>{if(!controller.signal.aborted)setPostalMessage('Não foi possível confirmar o prefixo. Confirme o destino; a gravação não é bloqueada por esta consulta.')})
    },400)
    return()=>{clearTimeout(timer);controller.abort()}
  },[auth,destination.country,destination.postalCode])
  useEffect(()=>{setFrequentRecipients([]);setFrequentError('');if(!customer)return
    const controller=new AbortController()
    void requestJson<FrequentRecipient[]>(auth,`/shipments/customer/${encodeURIComponent(customer.id)}/recipients`,{signal:controller.signal})
      .then(rows=>{if(!controller.signal.aborted)setFrequentRecipients(rows)})
      .catch(()=>{if(!controller.signal.aborted)setFrequentError('Não foi possível carregar as moradas frequentes.')})
    return()=>controller.abort()
  },[auth,customer?.id])
  function chooseRecipient(index:string){if(!index)return;const recipient=frequentRecipients[Number(index)],root=formRef.current?.querySelector('[aria-label="Local de entrega"]');if(!recipient||!root)return
    for(const [name,value] of Object.entries({'Entidade':recipient.designation,'Morada':recipient.address,'Código postal':recipient.postalCode,'Localidade':recipient.locality,'País (ISO)':recipient.country,'P. contacto':'','NIF':'','Telefone':''})){const input=root.querySelector<HTMLInputElement>(`[name="${name}"]`);if(input)input.value=value}
    setServiceId('');setServices([]);setTable(null);setQuote(null);setQuoteError('');setDestination({country:recipient.country,postalCode:recipient.postalCode});setDirty(true)
  }
  const [shipmentDate,setShipmentDate]=useState(initial?.shipmentDate??today()),[table,setTable]=useState<AssignedTable|null>(null),[weight,setWeight]=useState(String(initial?.actualWeightKg??'')),[quote,setQuote]=useState<Quote|null>(null),[quoteError,setQuoteError]=useState('')
  const [volumes,setVolumes]=useState(String(initial?.parcelCount??1))
  const [codAmount,setCodAmount]=useState(String(initial?.feeInputs?.codAmount??'')),[feeQuantity,setFeeQuantity]=useState(String(initial?.feeInputs?.enteredQuantity??'')),[returnShipment,setReturnShipment]=useState(details?.returnShipment??false)
  const [carrierId,setCarrierId]=useState(details?.supplierId??'')
  useEffect(()=>{
    if(!details||!formRef.current)return
    const form=formRef.current
    const put=(root:Element,name:string,value:unknown)=>{const field=root.querySelector<HTMLInputElement|HTMLTextAreaElement|HTMLSelectElement>(`[name="${name}"]`);if(field)field.value=String(value??'')}
    for(const [name,value] of Object.entries({'Entrega':details.deliveryDate,'Referência':details.reference,'Referência 2':details.reference2,driverName:details.driverName,vehicleRegistration:details.vehicleRegistration,'Kms':details.kilometres,postage:details.postage,'Cobrança (€)':initial?.feeInputs?.codAmount,deliveryNotes:details.deliveryNotes,internalNotes:details.internalNotes}))put(form,name,value)
    const noPickup=form.querySelector<HTMLInputElement>('[name="noPickup"]');if(noPickup)noPickup.checked=details.noPickup
    details.expenses.forEach((expense,i)=>{
      const row=form.querySelectorAll('[aria-label="Despesas"] tbody tr')[i];if(!row)return
      const date=row.querySelector<HTMLInputElement>('input[type="date"]'),description=row.querySelector<HTMLInputElement>('input[aria-label^="Descrição"]'),amount=row.querySelector<HTMLInputElement>('input[type="number"]');
      if(date)date.value=expense.date??'';if(description)description.value=expense.description;if(amount)amount.value=String(expense.subtotal)
    })
    for(const [title,place] of [['Local de recolha',details.pickup],['Local de entrega',details.delivery]] as const){
      const root=form.querySelector(`[aria-label="${title}"]`)!;
      for(const [name,key] of Object.entries({'Entidade':'designation','P. contacto':'contactName','NIF':'taxNumber','Morada':'address','Código postal':'postalCode','Localidade':'locality','País (ISO)':'country','Telefone':'phone'}))put(root,name,place?.[key as keyof typeof place])
    }
  },[]) // Restore the persisted snapshot once, never replace edits with current customer data.
  useEffect(()=>{if(restoreService.current&&services.length){const match=services.find(s=>s.code===restoreService.current);setServiceId(match?.id??'');restoreService.current=undefined}},[services])
  const [carriers,setCarriers]=useState<{id:string;designation:string}[]>([])
  const cargo=useMemo(()=>{try{return {value:cargoInput(goods),error:''}}catch(e){return {value:null,error:(e as Error).message}}},[goods])
  const effectiveWeight=cargo.value?.actualWeightKg??weight, effectiveVolumes=cargo.value?.parcelCount??Number(volumes)
  useEffect(()=>{setServiceId('');setServices([]);setTable(null);setQuote(null);setServiceError('');if(!customer||!shipmentDate||!destination.postalCode.trim()||!destination.country.trim()){setServiceLoading(false);return}
    const controller=new AbortController();setServiceLoading(true)
    const params=new URLSearchParams({country:destination.country.trim().toUpperCase(),postalCode:destination.postalCode.trim(),shipmentDate})
    const timer=setTimeout(()=>void pricingJson<{table:AssignedTable;services:Service[]}>(auth,`/customers/${customer.id}/services?`+params,{signal:controller.signal}).then(result=>{if(!controller.signal.aborted){setServices(result.services.filter(s=>s.active));setTable(result.table)}}).catch(e=>{if(!controller.signal.aborted)setServiceError(e.message)}).finally(()=>{if(!controller.signal.aborted)setServiceLoading(false)}),200)
    return()=>{clearTimeout(timer);controller.abort()}
  },[auth,destination,customer,shipmentDate])
  useEffect(()=>{setQuote(null);setQuoteError('');const service=services.find(s=>s.id===serviceId);if(!customer||!table?.planId||!service||cargo.error)return
    if(!(Number(effectiveWeight)>0)||!Number.isInteger(effectiveVolumes)||effectiveVolumes<1){if(effectiveWeight)setQuoteError('Indique peso líquido e número de volumes positivos.');return}
    const controller=new AbortController();const body={customerId:customer.id,planId:table.planId,routeCode:service.code,country:destination.country.trim().toUpperCase(),postalCode:destination.postalCode.trim(),shipmentDate,actualWeightKg:effectiveWeight,parcelCount:effectiveVolumes,pieces:cargo.value?.pieces??[],feeInputs:{codAmount:codAmount===''?null:codAmount,enteredQuantity:feeQuantity===''?null:feeQuantity,returnShipment,supplierId:carrierId||null}};const timer=setTimeout(()=>void pricingJson<Quote>(auth,`/customers/${customer.id}/quote`,{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify(body),signal:controller.signal})
      .then(value=>{if(!controller.signal.aborted)setQuote(value)}).catch(e=>{if(!controller.signal.aborted)setQuoteError(e.message)}),250)
    return()=>{clearTimeout(timer);controller.abort()}
  },[auth,customer,table,serviceId,services,effectiveWeight,effectiveVolumes,cargo,destination,shipmentDate,codAmount,feeQuantity,returnShipment,carrierId,recalculate])
  const kg=(value:number|undefined)=>value==null?'':value.toLocaleString('pt-PT',{maximumSignificantDigits:16})
  const money=(value:number)=>new Intl.NumberFormat('pt-PT',{style:'currency',currency:quote?.currency??'EUR'}).format(value)
  useEffect(()=>{const controller=new AbortController()
    void requestJson<{id:string;designation:string}[]>(auth,'/operational-services/carriers',{signal:controller.signal}).then(setCarriers).catch(()=>{if(!controller.signal.aborted)setError('Não foi possível carregar os transportadores.')})
    if(auth.roles.some(r=>['ADMIN','ACCOUNTING'].includes(r)))void requestJson<Supplier[]>(auth,'/suppliers',{signal:controller.signal}).then(rows=>setSuppliers(rows.filter(r=>r.data.active))).catch(()=>{if(!controller.signal.aborted)setError('Não foi possível carregar os fornecedores.')})
    return()=>controller.abort()
  },[auth])
  function supplier(label='Fornecedor',carriersOnly=false,saved=''){return <label>{label}<select aria-label={label} {...(carriersOnly?{value:carrierId}:{defaultValue:saved})} onChange={e=>{if(carriersOnly)setCarrierId(e.target.value)}}><option value="">Selecionar…</option>{!carriersOnly&&saved&&!suppliers.some(s=>s.id===saved)&&<option value={saved}>{saved}</option>}{carriersOnly?carriers.map(c=><option key={c.id} value={c.id}>{c.designation}</option>):suppliers.map(s=><option key={s.id} value={s.id}>{s.data.shortName}</option>)}</select></label>}
  function update(id:number,key:keyof Goods,value:string){setGoods(rows=>rows.map(row=>row.id===id?{...row,[key]:value}:row));setDirty(true)}
  async function save(event:FormEvent<HTMLFormElement>){
    event.preventDefault();if(savingRef.current||uncertain||!quote||!customer||cargo.error)return
    const form=event.currentTarget,service=services.find(s=>s.id===serviceId)
    if(!service)return
    const delivery=form.querySelector('[aria-label="Local de entrega"]')!
    const field=(root:Element,name:string)=>(root.querySelector<HTMLInputElement>(`input[name="${name}"]`)?.value??'').trim()
    const recipient={...initial?.recipient,designation:field(delivery,'Entidade'),contactName:field(delivery,'P. contacto'),address:field(delivery,'Morada'),postalCode:destination.postalCode.trim(),locality:field(delivery,'Localidade'),country:destination.country.trim().toUpperCase(),phone:field(delivery,'Telefone')}
    if(invalidPostalFormat(recipient.country,recipient.postalCode)){setError(recipient.country==='PT'?'Código postal de entrega inválido: indique 1234-567 ou 1234567.':'Código postal de entrega inválido: indique 5 algarismos.');setTab('Expedição');return}
    if(!recipient.designation||!recipient.address||!recipient.locality){setError('Preencha a entidade, morada e localidade do local de entrega.');setTab('Expedição');return}
    if(recipient.designation.length>200||recipient.address.length>500||recipient.locality.length>120||recipient.postalCode.length>20||recipient.contactName.length>200||recipient.phone.length>50||!/^[A-Z]{2}$/.test(recipient.country)){setError('Verifique o formato e o tamanho dos campos do local de entrega.');setTab('Expedição');return}
    let formDetails
    try{formDetails=shipmentDetails(form,goods,carrierId,returnShipment,shipmentDate,notifyEmail?notificationEmail:null,notifySms?notificationPhone:null)}
    catch(e){setError((e as Error).message);setTab(((e as {tab?:typeof tab}).tab)??'Expedição');return}
    if(collection&&(!formDetails.pickup?.phone||formDetails.noPickup)){setError('Indique o telefone do local de recolha. Uma recolha fora da zona de ação não pode ser uma entrega em armazém.');setTab('Expedição');return}
    const payload={customerId:customer.id,pricingPlanId:quote.planId,routeCode:service.code,shipmentDate,dueDate:null,parcelCount:effectiveVolumes,actualWeightKg:effectiveWeight,pieces:cargo.value?.pieces??[],recipient,paymentStatus:'PENDING',feeInputs:{codAmount:codAmount||null,enteredQuantity:feeQuantity||null,returnShipment,supplierId:carrierId||null},expectedPrice:{planId:quote.planId,planVersion:quote.planVersion,subtotal:quote.subtotal,vat:quote.vat,total:quote.total,currency:quote.currency},formDetails}
    savingRef.current=true;setSaving(true);setError('')
    try{
      const endpoint=collection?'/shipments/collections'+(collection.id?'/'+collection.id:''):edit?'/shipments/'+edit.id:'/shipments/complete'
      const response=await auth.fetch(apiUrl+endpoint,{method:edit?'PUT':'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify(edit?{...(collection?{version:collection.version}:{}),revision:edit.revision,shipment:{...payload,dueDate:initial?.dueDate??null}}:payload)})
      if(edit&&response.status===409){setUncertain(true);throw new Error('O envio ou a sua configuração foi alterado. Feche e volte a abrir o envio; as suas alterações não foram gravadas.')}
      if(!response.ok){const problem=await response.json().catch(()=>({}));if(response.status>=500)setUncertain(true);else setRecalculate(n=>n+1);throw new Error(problem.message??'Não foi possível guardar o envio. Confirme os dados.')}
      const result=await response.json().catch(()=>null)
      if(response.status!==(edit?200:201)||!result?.id||!result?.shipmentNumber){setUncertain(true);throw new Error('A gravação ainda não foi confirmada. Consulte a lista de envios.')}
      setDirty(false);onSaved()
    }catch(e){if(e instanceof TypeError)setUncertain(true);setError((e as Error).message)}finally{savingRef.current=false;setSaving(false)}
  }
  return <EditorDialog title={collection?(edit?'Editar Recolha '+collection.number:'Criar Recolha'):edit?'Editar Envio '+edit.shipmentNumber:'Criar Envio'} dirty={dirty} busy={saving} onClose={onClose}>
    <div className="shipment-composer">
      <nav aria-label="Abas do envio">{tabs.map(t=><button type="button" key={t} aria-current={tab===t?'page':undefined} className="secondary" onClick={()=>setTab(t)}>{t}</button>)}</nav>
      {error&&<p role="alert">{error}</p>}
      {(cargo.error||quoteError)&&<p role="alert">{cargo.error||quoteError}</p>}
      <form ref={formRef} noValidate onSubmit={save} onChange={()=>setDirty(true)}>
        <fieldset disabled={saving||uncertain} style={{border:0,padding:0,margin:0,minWidth:0}}>
        <section hidden={tab!=='Expedição'} aria-label="Expedição">
          <div className="composer-top"><CustomerPicker auth={auth} value={customer} onChange={c=>{setCustomer(c);setDirty(true)}}/>
            <label className="composer-service">Serviço<select aria-label="Serviço" value={serviceId} disabled={serviceLoading||!customer||!destination.postalCode.trim()||!table} onChange={e=>setServiceId(e.target.value)}><option value="">{!customer?'Selecione o cliente':serviceLoading?'A validar…':!destination.postalCode.trim()?'Indique o destino':services.length?'Selecionar…':'Sem serviço disponível'}</option>{services.map(s=><option key={s.id} value={s.id}>{s.code} — {s.designation}</option>)}</select></label>
            <div className="composer-pickup-date"><Field label="Recolha" type="date" value={shipmentDate} onChange={setShipmentDate}/></div><div className="composer-delivery-date"><Field label="Entrega" type="date"/></div>
            <div className="composer-reference"><Field label="Referência"/></div><div className="composer-reference2"><Field label="Referência 2"/></div><div className="composer-supplier">{supplier('Fornecedor',true)}</div>
            <label className="composer-driver">Motorista<input name="driverName" maxLength={200} placeholder="Opcional" aria-label="Motorista (opcional)"/></label>
            <label className="composer-vehicle">Carro<input name="vehicleRegistration" maxLength={30} placeholder="Matrícula (opcional)" aria-label="Carro — matrícula (opcional)"/></label>
          </div>
          {table&&<p className="shipments-note">Tabela aplicada: {table.code} — {table.designation} · v{table.version}</p>}
          {customer&&destination.postalCode.trim()&&destination.country.trim()&&!serviceLoading&&!serviceError&&!services.length?<p className="shipments-note">Nenhum serviço com preço configurado na tabela do cliente cobre este destino final. A referência da zona de faturação pode estar incompleta; confirme a configuração. A validação do prefixo não confirma a cobertura GLS.</p>:null}
          {serviceError&&<p role="alert">{serviceError}</p>}
          {customer&&<div className="frequent-recipient-picker"><label>Morada frequente de entrega<select aria-label="Morada frequente de entrega" value="" onChange={event=>chooseRecipient(event.target.value)}><option value="">Selecionar destinatário…</option>{frequentRecipients.map((recipient,index)=><option key={JSON.stringify([recipient.code,recipient.designation,recipient.address,recipient.postalCode,recipient.locality,recipient.country])} value={String(index)}>{recipient.designation} — {recipient.address}, {recipient.postalCode} {recipient.locality}</option>)}</select></label>{frequentError&&<span role="status">{frequentError}</span>}</div>}
          <div className="composer-places"><Place key={customer?.id??'no-customer'} title="Local de recolha" customer={customer}/><Place title="Local de entrega" postalMessage={postalMessage} onDestination={(key,value)=>{setServiceId('');setServices([]);setTable(null);setQuote(null);setQuoteError('');setDestination(current=>({...current,[key]:value}))}}/></div>
          <div className="composer-bottom composer-bottom-aligned">
            <div className="composer-measures"><label>Volumes<input type="number" min="1" step="1" readOnly={Boolean(cargo.value)||Boolean(cargo.error)} value={cargo.value?.parcelCount??volumes} onChange={e=>setVolumes(e.target.value)}/></label><label>Peso total (kg)<input type="number" min="0" step="any" readOnly={Boolean(cargo.value)||Boolean(cargo.error)} value={effectiveWeight} onChange={e=>setWeight(e.target.value)}/></label><label>Peso volumétrico (kg)<input readOnly value={kg(quote?.volumetricWeightKg)} placeholder="A calcular"/></label><Field label="Kms" type="number"/></div>
            <div className="composer-payment"><label>Portes<select name="postage" defaultValue=""><option value="">Selecionar…</option><option value="CLIENT">Cliente</option></select></label><Field label="Cobrança (€)" type="number" onChange={setCodAmount}/>{!collection&&<label className="composer-check"><input name="noPickup" type="checkbox"/>Sem recolha (entrega em armazém)</label>}<label className="composer-check"><input type="checkbox" checked={returnShipment} onChange={e=>setReturnShipment(e.target.checked)}/>Retorno encomenda</label></div>
            <div className="composer-notes"><label>Observações de entrega<textarea name="deliveryNotes" rows={2}/></label><label>Notas internas<textarea name="internalNotes" rows={2}/></label><div className="composer-totals" aria-label="Resumo do envio"><span>Subtotal {quote?money(quote.subtotal):'—'}</span><span>Total {quote?money(quote.total):'—'}</span><span>Custos {money(0)}</span><span>Ganho {quote?money(quote.subtotal):'—'}</span></div></div>
          </div>
        </section>
        <section hidden={tab!=='Mercadoria'} aria-label="Mercadoria"><p className="field-help">Peso e dimensões por unidade. A quantidade multiplica o peso e o volume da linha.</p><div className="composer-table"><table><thead><tr>{['Vol.','Qtd.','Embalagem','Descrição mercadoria','Comprimento (cm)','Largura (cm)','Altura (cm)','Peso/un. (kg)','m³ total',''].map((s,i)=><th key={i}>{s}</th>)}</tr></thead><tbody>
          {goods.map((row,index)=><tr key={row.id}><td>{index+1}</td>{(['quantity','packaging','description','length','width','height','weight'] as const).map(key=><td key={key}>{key==='packaging'?<select aria-label={`Embalagem ${index+1}`} value={row[key]} onChange={e=>update(row.id,key,e.target.value)}><option value="">Selecionar…</option><option>Caixa</option><option>Documento</option><option>Palete</option></select>:<input aria-label={`${key} ${index+1}`} type={key==='description'?'text':'number'} min={key==='quantity'?1:0} step={key==='quantity'?1:'any'} value={row[key]} onChange={e=>update(row.id,key,e.target.value)}/>}</td>)}<td><output>{row.length&&row.width&&row.height?(Number(row.length)*Number(row.width)*Number(row.height)*Number(row.quantity)/1000000).toLocaleString('pt-PT',{maximumFractionDigits:6}):'—'}</output></td><td><button type="button" className="secondary" aria-label={`Remover volume ${index+1}`} onClick={()=>{setGoods(goods.filter(g=>g.id!==row.id));setDirty(true)}}>×</button></td></tr>)}
        </tbody></table></div><button type="button" data-ui-action="create" onClick={()=>{setGoods([...goods,emptyGoods(nextId)]);setNextId(nextId+1);setDirty(true)}}>+ Adicionar nova linha</button></section>
        <section hidden={tab!=='Despesas'} aria-label="Despesas"><div className="composer-table"><table><thead><tr>{['Data','Descrição','Fornecedor','Subtotal (€)','IVA','Aprovado','Fatura compra',''].map((s,i)=><th key={i}>{s}</th>)}</tr></thead><tbody>{expenses.map((id,index)=><tr key={id}><td><input aria-label={`Data da despesa ${index+1}`} type="date" defaultValue={today()}/></td><td><input aria-label={`Descrição da despesa ${index+1}`}/></td><td>{supplier('Fornecedor',false,details?.expenses[id-1]?.supplierId??'')}</td><td><input aria-label={`Subtotal da despesa ${index+1}`} type="number" min="0" step="0.01"/></td><td><input disabled value="Automático"/></td><td><input type="checkbox" disabled aria-label="Aprovação indisponível"/></td><td>Por lançar</td><td><button type="button" className="secondary" aria-label={`Remover despesa ${index+1}`} onClick={()=>{setExpenses(expenses.filter(e=>e!==id));setDirty(true)}}>×</button></td></tr>)}</tbody></table></div><button type="button" data-ui-action="create" onClick={()=>{setExpenses([...expenses,nextId]);setNextId(nextId+1);setDirty(true)}}>+ Adicionar outra despesa</button></section>
        <section hidden={tab!=='Preços e Taxas'} aria-label="Preços e Taxas"><div className="composer-prices">{[
          ['Opções faturação','Data faturação','Taxa IVA','Condição pagamento','Contexto IVA','Artigo faturação'],
          ['Preços venda','Zona faturação','Preço base','Preço unidade adicional','Total transporte','Taxa combustível','Taxas adicionais','Total taxas'],
          ['Preços compra','Transporte','Taxa combustível','Taxas adicionais'],
          ['Resumo','Subtotal venda','IVA venda','Total venda','Total custos','Ganho']
        ].map(([title,...fields])=><section key={title}><h3>{title}</h3>{fields.map(label=><label key={label}>{label}<input readOnly value={title==='Preços compra'||label==='Total custos'?money(0):quote?({'Data faturação':shipmentDate,'Taxa IVA':quote.breakdown?`${quote.breakdown.transportVatPercent}%`:'','Preço base':money(quote.breakdown?.bracketPrice??quote.basePrice),'Preço unidade adicional':quote.breakdown?.additionalUnitPrice==null?'Não configurado':money(quote.breakdown.additionalUnitPrice),'Total transporte':money(quote.basePrice),'Taxa combustível':money(quote.fuelSurcharge),'Taxas adicionais':quote.breakdown?money(quote.breakdown.feeAmount-quote.fuelSurcharge):'','Total taxas':quote.breakdown?money(quote.breakdown.feeAmount):'','Subtotal venda':money(quote.subtotal),'IVA venda':money(quote.vat),'Total venda':money(quote.total),'Ganho':money(quote.subtotal)} as Record<string,string>)[label]??'':''} placeholder="Não disponível"/></label>)}</section>)}</div>
        <p className="field-help">Custos provisoriamente fixados em 0 €. Ganho = subtotal antes de taxas − custos. As despesas registadas ainda não entram no apuramento.</p>
        <label>Quantidade para taxa adicional<input type="number" min="0" step="any" value={feeQuantity} onChange={e=>setFeeQuantity(e.target.value)} placeholder="Quando exigida pela taxa"/></label>
        {quote?.breakdown&&<p aria-label="Detalhe do cálculo">Escalão até {kg(quote.breakdown.bracketLimitKg)} kg: {money(quote.breakdown.bracketPrice)} · Adicionais de peso ({quote.breakdown.additionalBlocks} blocos): {money(quote.breakdown.additionalWeightPrice)} · Subtotal antes de taxas: {money(quote.subtotal)} · {quote.breakdown.feeName??'Sem taxa em vigor'}: {money(quote.breakdown.feeAmount)} · IVA: {money(quote.vat)} · Total a pagar: {money(quote.total)}</p>}
        </section>
        <p className="composer-weight-summary" aria-live="polite">Peso líquido: {quote?kg(quote.actualWeightKg)+' kg':'—'} · Peso volumétrico: {quote?kg(quote.volumetricWeightKg)+' kg':'—'} · <strong>Peso faturável: {quote?kg(quote.chargeableWeightKg)+' kg':'—'}</strong></p>
        <footer><div className="composer-output"><span>Imprimir</span><label className="composer-check"><input type="checkbox" disabled/>Guias</label><label className="composer-check"><input type="checkbox" disabled/>Etiquetas</label><span>Notificar</span>
          <div className="composer-notification"><label className="composer-check"><input type="checkbox" checked={notifyEmail} onChange={e=>setNotifyEmail(e.target.checked)}/>E-mail</label>{notifyEmail&&<input className="composer-notification-email" aria-label="E-mail para notificação" type="email" placeholder="email@exemplo.pt" maxLength={254} value={notificationEmail} onChange={e=>setNotificationEmail(e.target.value)}/>}</div>
          <div className="composer-notification"><label className="composer-check"><input type="checkbox" checked={notifySms} onChange={e=>setNotifySms(e.target.checked)}/>SMS</label>{notifySms&&<input className="composer-notification-phone" aria-label="Telefone para SMS" type="tel" placeholder="+351 900 000 000" maxLength={30} value={notificationPhone} onChange={e=>setNotificationPhone(e.target.value)}/>}</div>
        </div><button type="submit" disabled={!quote||!!cargo.error||saving||uncertain}>{saving?'A guardar…':'Gravar'}</button></footer>
        {uncertain&&<p role="alert">Não foi possível confirmar a gravação. Consulte a lista de envios antes de voltar a criar este envio, para evitar duplicados.</p>}
        </fieldset>
      </form>
    </div>
  </EditorDialog>
}
