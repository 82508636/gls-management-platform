import {useRef,useState,type FormEvent} from 'react'
import type {AuthSession} from './auth'
import {EditorDialog} from './ShipmentForms'
import {apiUrl} from './api'
export function ShipmentNotesEdit({auth,shipment,onClose,onSaved}:{auth:AuthSession;shipment:{id:string;shipmentNumber:string;revision:number;formDetails?:{driverName?:string|null;vehicleRegistration?:string|null;deliveryNotes?:string|null;internalNotes?:string|null}|null};onClose:()=>void;onSaved:()=>void}){
  const [busy,setBusy]=useState(false),[dirty,setDirty]=useState(false),[error,setError]=useState(''),[blocked,setBlocked]=useState(false)
  const saving=useRef(false)
  async function save(e:FormEvent<HTMLFormElement>){
    e.preventDefault();if(saving.current||blocked)return
    const data=new FormData(e.currentTarget),payload={revision:shipment.revision,...Object.fromEntries(data.entries())}
    saving.current=true;setBusy(true);setError('')
    try{
      const r=await auth.fetch(apiUrl+`/shipments/${shipment.id}/notes`,{method:'PUT',headers:{'Content-Type':'application/json'},body:JSON.stringify(payload)})
      if(r.status===409){setBlocked(true);throw new Error('O envio foi alterado ou deixou de permitir edição. Feche e volte a abrir o envio.')}
      if(r.status!==200){if(r.status>=500||r.status===202)setBlocked(true);throw new Error('Não foi possível confirmar a gravação. Consulte o envio antes de repetir.')}
      const result=await r.json();if(result.id!==shipment.id)throw new Error('Resposta de gravação inválida.')
      onSaved()
    }catch(e){if(e instanceof TypeError)setBlocked(true);setError((e as Error).message)}finally{saving.current=false;setBusy(false)}
  }
  return <EditorDialog title={'Editar notas — '+shipment.shipmentNumber} dirty={dirty} busy={busy} onClose={onClose}>
    <p>Estes campos não alteram o preço. Os restantes dados e os valores guardados são preservados.</p>
    {error&&<p role="alert">{error}</p>}
    <form onSubmit={save} onChange={()=>setDirty(true)}><fieldset disabled={busy||blocked}>
      <label>Motorista<input name="driverName" maxLength={200} defaultValue={shipment.formDetails?.driverName??''}/></label>
      <label>Viatura<input name="vehicleRegistration" maxLength={30} defaultValue={shipment.formDetails?.vehicleRegistration??''}/></label>
      <label>Observações de entrega<textarea name="deliveryNotes" maxLength={4000} defaultValue={shipment.formDetails?.deliveryNotes??''}/></label>
      <label>Notas internas<textarea name="internalNotes" maxLength={4000} defaultValue={shipment.formDetails?.internalNotes??''}/></label>
      <button type="submit">Guardar alterações</button>
    </fieldset></form>
  </EditorDialog>
}
