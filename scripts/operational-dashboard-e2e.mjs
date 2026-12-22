// Invoked exclusively after us08-integration-check has verified the test topology.
import assert from 'node:assert/strict'
import {randomBytes,randomUUID} from 'node:crypto'

export async function checkOperationalDashboard({call,sql,shipment,browser,app,api,admin,day}){
 const suffix=randomBytes(8).toString('hex'),password=`Test-${randomBytes(20).toString('base64url')}!aA1`
 const accounts=[],collaborators=[],contexts=[]
 const id=shipment.id
 assert(/^[a-f0-9-]{36}$/i.test(id))
 try{
  for(let n=0;n<2;n++){
   const username=`dashboard-${suffix}-${n}`
   const collaborator=await call('/collaborators','POST',{fullName:`Motorista ${suffix} ${n}`,accountProfileId:'DRIVER',professionalCategoryId:'2',agency:'LTFT',active:true,details:{}},201)
   collaborators.push(collaborator.id)
   const account=await call('/admin/users','POST',{username,email:`${username}@example.test`,firstName:'Motorista',lastName:`Teste${n}`,role:'DRIVER',temporaryPassword:password,requirePasswordChange:false,collaboratorId:n===0?null:collaborator.id},201)
   accounts.push(account.id)
   if(n===0){
    const link=await call(`/admin/users/${account.id}/collaborator`,'POST',{collaboratorId:collaborator.id})
    assert.equal(link.collaboratorId,collaborator.id)
    await call(`/admin/users/${account.id}/collaborator`,'POST',{collaboratorId:collaborator.id},409)
   }
   const context=await browser.newContext();contexts.push(context);const page=await context.newPage();page.setDefaultTimeout(120000)
   let token
   page.on('request',request=>{if(request.url().includes('/shipments/tasks/driver')&&request.headers().authorization)token=request.headers().authorization})
   await page.goto(`${app}/painel-operacional`)
   await page.getByRole('button',{name:'Login',exact:true}).click()
   await page.locator('input[name="username"]').fill(username);await page.locator('input[name="password"]').fill(password)
   await page.getByRole('button',{name:/Sign In|Entrar|Iniciar sessão/i}).click()
   await page.getByRole('tab',{name:/Tarefas por aceitar/}).waitFor()
   await page.getByText(shipment.shipmentNumber,{exact:true}).waitFor()
   assert(token,'Token do motorista necessário para o ensaio')
   accounts[n]={id:account.id,token,page}
  }
  sql('shipment',`update shipments set shipment_date=DATE '${day}'-1,shipment_status='INCIDENT' where id='${id}'`)
  const incidents=await call(`/shipments/incidents?date=${day}`)
  assert(incidents.some(i=>i.shipmentId===id),'Incidência anterior continua visível')
  for(const a of accounts){
   const denied=await fetch(`${api}/shipments/incidents?date=${day}`,{headers:{Authorization:a.token}})
   assert.equal(denied.status,403,'Motorista não consulta incidências')
   await a.page.reload();await a.page.getByRole('tab',{name:/Tarefas por aceitar/}).waitFor()
   const row=a.page.locator('tbody tr').filter({hasText:shipment.shipmentNumber})
   await row.getByText('Dia anterior',{exact:true}).waitFor()
   assert.equal(await row.evaluate(el=>getComputedStyle(el.cells[0]).textDecorationLine.includes('underline')),true,'Tarefa anterior sublinhada')
  }
  const requests=accounts.map(a=>fetch(`${api}/shipments/tasks/${id}/accept`,{method:'POST',headers:{Authorization:a.token,'Content-Type':'application/json','Idempotency-Key':randomUUID()},body:JSON.stringify({version:0}),signal:AbortSignal.timeout(120000)}))
  const results=await Promise.all(requests)
  assert.deepEqual(results.map(r=>r.status).sort(),[200,409],'Só um motorista pode aceitar')
  const winner=accounts[results.findIndex(r=>r.status===200)],loser=accounts[results.findIndex(r=>r.status===409)]
  const completion=token=>fetch(`${api}/shipments/tasks/${id}/complete`,{method:'POST',headers:{Authorization:token,'Content-Type':'application/json','Idempotency-Key':randomUUID()},body:JSON.stringify({version:1}),signal:AbortSignal.timeout(120000)})
  assert.equal((await completion(loser.token)).status,409,'Outro motorista não conclui a tarefa')
  assert.equal((await completion(winner.token)).status,200,'Motorista associado conclui')
  assert.equal(sql('shipment',`select status from pickup_tasks where shipment_id='${id}'`),'COMPLETED')
  console.log('PASS painel: incidência anterior, bloqueio a motoristas, sublinhado, aceitação concorrente e conclusão pelo motorista correto.')
 } finally {
  for(const c of contexts)await c.close()
  sql('shipment',`delete from pickup_tasks where shipment_id='${id}'; update shipments set shipment_status='CREATED',shipment_date=DATE '${day}' where id='${id}'`)
  for(const collaboratorId of collaborators){
   assert(/^[a-f0-9-]{36}$/i.test(collaboratorId))
   sql('identity',`delete from collaborator_accounts where collaborator_id='${collaboratorId}'`)
   sql('workforce',`delete from collaborators where id='${collaboratorId}'`)
  }
  for(const account of accounts){const accountId=typeof account==='string'?account:account.id;assert(/^[a-f0-9-]{36}$/i.test(accountId));await admin(`/users/${accountId}`,{method:'DELETE'})}
 }
}
