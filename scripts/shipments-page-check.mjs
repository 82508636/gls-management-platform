import assert from 'node:assert/strict'
export async function checkShipmentsPage(page,app,gateway,root) {
  const loaded=page.waitForResponse(r=>r.url().startsWith(gateway+'/api/shipments?')&&r.request().method()==='GET')
  await page.goto(app+'/envios')
  const response=await loaded
  assert.equal(response.status(),200)
  const result=await response.json()
  await page.getByRole('heading',{name:'Envios e Serviços',exact:true}).waitFor()
  await page.getByRole('region',{name:'Lista de envios'}).waitFor()
  assert.equal(await page.locator('.shipments-table tbody tr').count(),Math.max(1,result.content.length))
  const filtered=page.waitForResponse(r=>r.url().includes('/api/shipments?')&&r.url().includes('status=DELIVERED'),{timeout:60000}).catch(error=>error)
  await page.getByLabel('Estado',{exact:true}).selectOption('DELIVERED')
  const filteredResponse=await filtered
  if(filteredResponse instanceof Error)throw filteredResponse
  assert.equal(filteredResponse.status(),200)
  const filteredResult=await filteredResponse.json()
  assert(filteredResult.content.every(row=>row.shipmentStatus==='DELIVERED'))
  await page.getByRole('region',{name:'Lista de envios'}).waitFor()
  await page.screenshot({path:root+'/work/runtime/shipments-page.png',fullPage:true})
  console.log('PASS shipments page: real API, list count, server status filter')
}
