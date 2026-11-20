export type Goods={id:number;quantity:string;packaging:string;description:string;length:string;width:string;height:string;weight:string}
export function cargoInput(goods:Goods[]) {
  const rows=goods.filter(row=>row.packaging||row.description||row.length||row.width||row.height||row.weight||row.quantity!=='1')
  if(!rows.length)return null
  if(rows.length>200)throw new Error('A mercadoria admite no máximo 200 linhas.')
  let units=0,total=0n
  const pieces=rows.map(row=>{
    const quantity=Number(row.quantity)
    if(!Number.isSafeInteger(quantity)||quantity<1)throw new Error('A quantidade deve ser um inteiro positivo.')
    units+=quantity
    if(units>2147483647)throw new Error('Quantidade de volumes inválida.')
    // Exact decimal addition prevents floating-point totals disagreeing with the backend.
    if(!/^\d+(\.\d{1,12})?$/.test(row.weight)||!(Number(row.weight)>0))throw new Error('Indique um peso líquido positivo por unidade em cada linha.')
    const [integer,fraction='']=row.weight.split('.')
    total+=(BigInt(integer)*1000000000000n+BigInt(fraction.padEnd(12,'0')))*BigInt(quantity)
    const dimensions=[row.length,row.width,row.height]
    if(dimensions.some(Boolean)&&!dimensions.every(value=>value.trim()!==''&&Number.isFinite(Number(value))&&Number(value)>0))throw new Error('Preencha comprimento, largura e altura positivos, ou deixe os três vazios.')
    return {quantity,packageType:({Caixa:'BOX',Documento:'DOCUMENT',Palete:'PALLET'} as Record<string,string>)[row.packaging]??null,weightKg:row.weight,
      lengthCm:row.length||null,widthCm:row.width||null,heightCm:row.height||null}
  })
  const fraction=(total%1000000000000n).toString().padStart(12,'0').replace(/0+$/,'')
  return {parcelCount:units,actualWeightKg:`${total/1000000000000n}${fraction?'.'+fraction:''}`,pieces}
}
