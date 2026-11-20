import type {Goods} from './shipmentWeight'
import {cargoInput} from './shipmentWeight'

export function shipmentDetails(form:HTMLFormElement,goods:Goods[],supplierId:string,returnShipment:boolean,shipmentDate:string,email:string|null,phone:string|null){
  const text=(root:Element,name:string)=>(root.querySelector<HTMLInputElement|HTMLTextAreaElement|HTMLSelectElement>(`[name="${name}"]`)?.value??'').trim()
  const fail=(message:string,tab='Expedição'):never=>{throw Object.assign(new Error(message),{tab})}
  const limit=(value:string,max:number,label:string,tab='Expedição')=>{if(value.length>max)fail(`${label}: máximo de ${max} caracteres.`,tab);return value}
  const noPickup=!!form.querySelector<HTMLInputElement>('[name="noPickup"]')?.checked
  const region=form.querySelector('[aria-label="Local de recolha"]')!
  const pickup={designation:limit(text(region,'Entidade'),200,'Entidade'),contactName:limit(text(region,'P. contacto'),200,'Contacto'),taxNumber:limit(text(region,'NIF'),30,'NIF'),address:limit(text(region,'Morada'),500,'Morada'),postalCode:limit(text(region,'Código postal'),20,'Código postal'),locality:limit(text(region,'Localidade'),120,'Localidade'),country:text(region,'País (ISO)').toUpperCase(),phone:limit(text(region,'Telefone'),50,'Telefone'),operationalCentre:'LTFT'}
  const deliveryRegion=form.querySelector('[aria-label="Local de entrega"]')!
  const delivery={designation:text(deliveryRegion,'Entidade'),contactName:text(deliveryRegion,'P. contacto'),taxNumber:limit(text(deliveryRegion,'NIF'),30,'NIF'),address:text(deliveryRegion,'Morada'),postalCode:text(deliveryRegion,'Código postal'),locality:text(deliveryRegion,'Localidade'),country:text(deliveryRegion,'País (ISO)').toUpperCase(),phone:text(deliveryRegion,'Telefone'),operationalCentre:'LTFT'}
  if(!noPickup&&(!pickup.designation||!pickup.address||!pickup.postalCode||!pickup.locality||!/^[A-Z]{2}$/.test(pickup.country)))fail('Preencha a entidade, morada, código postal, localidade e país de recolha, ou selecione Sem recolha.')
  const deliveryDate=text(form,'Entrega')||null
  if(deliveryDate&&deliveryDate<shipmentDate)fail('A data de entrega não pode ser anterior à recolha.')
  const kms=text(form,'Kms')
  if(kms&&(!Number.isFinite(Number(kms))||Number(kms)<0||Number(kms)>99999999))fail('Indique uma distância válida, não negativa.')
  const rows=goods.filter(row=>row.packaging||row.description||row.length||row.width||row.height||row.weight||row.quantity!=='1')
  const cargo=cargoInput(goods)
  const merchandise=rows.map((row,index)=>{if(!row.description.trim())fail(`Indique a descrição da mercadoria na linha ${index+1}.`,'Mercadoria');return {description:limit(row.description.trim(),500,'Descrição','Mercadoria'),piece:cargo!.pieces[index]}})
  const expenses=Array.from(form.querySelectorAll('[aria-label="Despesas"] tbody tr')).map(row=>{
    const description=row.querySelector<HTMLInputElement>('input[aria-label^="Descrição"]')?.value.trim()??''
    const amount=row.querySelector<HTMLInputElement>('input[type="number"]')?.value??''
    const supplier=row.querySelector('select')?.value||null
    if(!description&&!amount&&!supplier)return null
    const date=row.querySelector<HTMLInputElement>('input[type="date"]')?.value
    if(!date||!description||amount===''||!Number.isFinite(Number(amount))||Number(amount)<0||! /^\d{1,10}(\.\d{1,2})?$/.test(amount))fail('Preencha data, descrição e subtotal válido em cada despesa iniciada.','Despesas')
    return {date,description:limit(description,500,'Descrição','Despesas'),supplierId:supplier,subtotal:amount}
  }).filter(row=>row!==null)
  if(expenses.length>100)fail('São permitidas no máximo 100 despesas.','Despesas')
  if(email!==null&&(!email.trim()||email.length>254||!/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(email)))fail('Indique um e-mail válido para a preferência de notificação.')
  if(phone!==null&&!/^[+0-9 ()-]{5,30}$/.test(phone))fail('Indique um telefone válido para a preferência de SMS.')
  return {version:2,reference:limit(text(form,'Referência'),100,'Referência'),reference2:limit(text(form,'Referência 2'),100,'Referência 2'),deliveryDate,supplierId:supplierId||null,
    driverName:limit(text(form,'driverName'),200,'Motorista')||null,vehicleRegistration:limit(text(form,'vehicleRegistration'),30,'Viatura')||null,kilometres:kms||null,postage:text(form,'postage')||null,noPickup,returnShipment,
    pickup,delivery,
    deliveryTaxNumber:limit(text(form.querySelector('[aria-label="Local de entrega"]')!,'NIF'),30,'NIF'),
    goods:merchandise,expenses,deliveryNotes:limit(text(form,'deliveryNotes'),4000,'Observações'),internalNotes:limit(text(form,'internalNotes'),4000,'Notas internas'),
    notificationEmail:email?.trim()??null,notificationPhone:phone?.trim()??null}
}
