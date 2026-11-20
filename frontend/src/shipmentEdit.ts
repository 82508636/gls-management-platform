import type {shipmentDetails} from './shipmentDetails'
export type SavedShipmentRequest = {
  customerId:string;routeCode:string;shipmentDate:string;dueDate:string|null;parcelCount:number;actualWeightKg:number;
  paymentStatus:string;formDetails:ReturnType<typeof shipmentDetails>;
  recipient?:{code?:string|null;email?:string|null;mobile?:string|null};
  feeInputs?:{codAmount:number|null;enteredQuantity:number|null;returnShipment:boolean;supplierId:string|null}|null;
}
export type ShipmentEdit = {id:string;shipmentNumber:string;revision:number;customerCode:string;customerName:string;editRequest:SavedShipmentRequest}
export function prepareShipmentEdit(row:{id:string;shipmentNumber:string;revision:number;customerCode:string;customerName:string;customerId:string;routeCode:string;shipmentDate:string;dueDate:string;parcelCount:number;actualWeightKg:number;paymentStatus:string;recipientCode?:string|null;formDetails?:unknown;editRequest?:SavedShipmentRequest|null}):ShipmentEdit|null {
  if(row.editRequest?.formDetails?.version===2)return {...row,editRequest:row.editRequest}
  const details=row.formDetails as SavedShipmentRequest['formDetails']|null
  if(details?.version!==2||!details.delivery||!Array.isArray(details.goods)||!Array.isArray(details.expenses))return null
  return {...row,editRequest:{customerId:row.customerId,routeCode:row.routeCode,shipmentDate:row.shipmentDate,dueDate:row.dueDate,parcelCount:row.parcelCount,actualWeightKg:row.actualWeightKg,paymentStatus:row.paymentStatus,recipient:{code:row.recipientCode},formDetails:details,
    feeInputs:{codAmount:null,enteredQuantity:null,returnShipment:details.returnShipment,supplierId:details.supplierId}}}
}
