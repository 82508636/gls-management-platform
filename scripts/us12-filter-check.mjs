import assert from 'node:assert/strict'
export async function checkShipmentFilters({sql,call,page,shipment,customer,prefix}){
  assert.match(prefix,/^[A-Za-z0-9_]+$/)
  try{
    sql('shipment',`insert into shipments select (jsonb_populate_record(null::shipments,to_jsonb(s)||jsonb_build_object(
      'id',gen_random_uuid(),'shipment_number','${prefix}-'||lpad(n::text,3,'0'),'external_reference','${prefix}-EXT-'||n,
      'customer_code','900012','customer_name','Cliente ${prefix}','recipient_designation','Destino teste',
      'route_code','S12','route_designation','Serviço ${prefix}','shipment_date',date '2026-01-01'+n,
      'recipient_country',case when n%2=0 then 'PT' else 'ES' end,'recipient_postal_code',case when n%2=0 then '4620-675' else '28001' end,
      'created_by','us12-${prefix}','parcel_count',n%3+1,'actual_weight_kg',n,
      'shipment_status',(array['CREATED','IN_TRANSIT','DELIVERED','CANCELLED'])[n%4+1],
      'payment_status',case when n%2=0 then 'PENDING' else 'PAID' end,
      'paid_at',case when n%2=0 then null else now() end,
      'form_details',jsonb_build_object('reference',case when n=1 then '${prefix}needle' else 'plain' end,'reference2',case when n=2 then '${prefix}literal%_!' else 'plain' end)
    ))).* from shipments s cross join generate_series(1,52) n where s.id='${shipment.id}' and s.customer_id='${customer.id}'`)
    const base={query:prefix,size:'25'}
    const list=params=>call('/shipments?'+new URLSearchParams({...base,...params}))
    const pages=await Promise.all([0,1,2].map(page=>list({page:String(page)})))
    assert.deepEqual(pages.map(p=>p.content.length),[25,25,2]);assert.ok(pages.every(p=>p.totalElements===52&&p.totalPages===3))
    assert.equal(new Set(pages.flatMap(p=>p.content.map(s=>s.id))).size,52)
    const tests=[
      [{query:prefix+'-001'},1],[{query:prefix+'needle'},1],[{query:prefix+'literal%_!'},1],
      [{status:'CREATED'},13],[{status:'DELIVERED'},13],[{paymentStatus:'PAID'},26],[{hideFinished:'true'},26],
      [{country:'pt'},26],[{postalCode:'28001'},26],[{customer:'900012'},52],[{customer:'cliente '+prefix.toLowerCase()},52],
      [{route:'S12'},52],[{route:'Serviço '+prefix},52],[{createdBy:'us12-'+prefix},52],
      [{from:'2026-01-11',to:'2026-01-21'},11],[{minParcels:'2',maxParcels:'2'},18],
      [{minWeight:'10',maxWeight:'20'},11],[{country:'PT',status:'CREATED',minWeight:'10',maxWeight:'20'},3],
      [{route:'NO-SUCH-SERVICE'},0]
    ]
    for(const [params,count] of tests){const r=await list(params);assert.equal(r.totalElements,count,JSON.stringify(params));assert.equal(r.totalPages,Math.ceil(count/25))}
    const last=await list({page:'99'});assert.equal(last.page,2);assert.equal(last.content.length,2)
    const empty=await list({page:'99',route:'NO-SUCH-SERVICE'});assert.equal(empty.page,0);assert.equal(empty.totalElements,0)
    await call('/shipments?'+new URLSearchParams({...base,minWeight:'20',maxWeight:'10'}),'GET',undefined,400)
    await page.goto('http://localhost:5173/envios')
    await page.getByLabel('Pesquisar envios',{exact:true}).fill(prefix)
    await page.getByRole('button',{name:'Pesquisar',exact:true}).click()
    await page.getByText('52 envios',{exact:true}).waitFor()
    await page.getByRole('button',{name:'Seguinte',exact:true}).click();await page.getByText('Página 2 de 3',{exact:true}).waitFor()
    await page.getByRole('button',{name:'Seguinte',exact:true}).click();await page.getByText('Página 3 de 3',{exact:true}).waitFor()
    assert.equal(await page.getByRole('region',{name:'Lista de envios'}).locator('tbody tr').count(),2)
    await page.getByLabel('Pesquisar envios',{exact:true}).fill(prefix+'needle');await page.getByRole('button',{name:'Pesquisar',exact:true}).click()
    await page.getByText('1 envios',{exact:true}).waitFor();await page.getByText('Página 1 de 1',{exact:true}).waitFor()
    await page.getByRole('button',{name:'Limpar filtros',exact:true}).click()
    assert.equal(await page.getByLabel('Pesquisar envios',{exact:true}).inputValue(),'')
    await page.getByLabel('Pesquisar envios',{exact:true}).fill(prefix);await page.getByRole('button',{name:'Pesquisar',exact:true}).click();await page.getByText('52 envios',{exact:true}).waitFor()
    await page.getByRole('button',{name:'Filtrar ▾',exact:true}).click()
    await page.getByLabel('Filtrar país destino',{exact:true}).fill('PT');await page.getByRole('button',{name:'Aplicar filtros',exact:true}).click()
    await page.getByText('26 envios',{exact:true}).waitFor()
    await page.getByRole('button',{name:'Seguinte',exact:true}).click();await page.getByText('Página 2 de 2',{exact:true}).waitFor()
    assert.equal(await page.getByRole('region',{name:'Lista de envios'}).locator('tbody tr').count(),1)
    sql('shipment',`delete from shipments where customer_id='${customer.id}' and shipment_number='${prefix}-052'`)
    await page.getByRole('button',{name:'Atualizar',exact:true}).click();await page.getByText('25 envios',{exact:true}).waitFor();await page.getByText('Página 1 de 1',{exact:true}).waitFor()
    assert.equal(await page.getByLabel('Filtrar país destino',{exact:true}).inputValue(),'PT')
    console.log('PASS US12: 52 isolated shipments, all supported filters, global search, literal escaping, pagination/counts and clear filters')
  }finally{
    sql('shipment',`delete from shipments where customer_id='${customer.id}' and left(shipment_number,${prefix.length+1})='${prefix}-'`)
    await page.goto('http://localhost:5173/envios')
  }
}
