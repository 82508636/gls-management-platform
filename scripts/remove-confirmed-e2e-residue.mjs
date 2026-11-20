// Explicitly approved cleanup of the three records inspected on 2026-10-07.
import {execFileSync} from 'node:child_process'
const compose=['compose','-f','compose.yaml','-f','compose.dev.yaml']
const config=JSON.parse(execFileSync('docker',[...compose,'config','--format','json'],{encoding:'utf8'}))
if(config.name!=='gls-management-platform')throw Error('Unexpected project')
function query(service,sql){const env=config.services[service].environment;return execFileSync('docker',[...compose,'exec','-T',service,'psql','-U',env.POSTGRES_USER,'-d',env.POSTGRES_DB,'-v','ON_ERROR_STOP=1','-At','-c',sql],{encoding:'utf8'})}
const plan='86c147d0-587f-49cd-b5c3-ae9ff7b85dd2',customer='56c9f731-1634-4279-a580-26cc6d3afd52',recipient='9ed5c3f5-53f1-46aa-8d43-fba02ae4e577'
for(const table of ['shipments','collection_requests']){
 const count=query('shipment-postgres',`SELECT count(*) FROM ${table} t WHERE row_to_json(t)::text ~ '${plan}|${customer}|${recipient}';`).trim()
 if(count!=='0')throw Error('Referenced by '+table+'; cleanup stopped')
}
const stamp=Date.now()
for(const service of ['pricing-postgres','customer-postgres']){
 const env=config.services[service].environment,path=`/tmp/confirmed-e2e-${stamp}-${service}.dump`
 execFileSync('docker',[...compose,'exec','-T',service,'pg_dump','-U',env.POSTGRES_USER,'-d',env.POSTGRES_DB,'-Fc','-f',path],{stdio:'pipe'})
 const dest=`work/runtime/confirmed-e2e-${stamp}-${service}.dump`
 execFileSync('docker',[...compose,'cp',`${service}:${path}`,dest],{stdio:'pipe'})
 console.log('Backup: '+dest)
}
console.log(query('pricing-postgres',`BEGIN; DELETE FROM pricing_plans WHERE id='${plan}' AND code='SHIP_E2E_31DF777CF4863230' AND created_by='e2e-shipment-31df777cf4863230' RETURNING id; COMMIT;`))
console.log(query('customer-postgres',`BEGIN; DELETE FROM customers WHERE id='${customer}' AND billing_reference='SHIP_E2E_F2AF910B3E1DEFAC' RETURNING id; DELETE FROM recipients WHERE id='${recipient}' AND designation='SHIP_E2E_F2AF910B3E1DEFAC' RETURNING id; COMMIT;`))
if(query('pricing-postgres',`SELECT count(*) FROM pricing_plans WHERE id='${plan}';`).trim()!=='0')throw Error('Plan remains')
if(query('customer-postgres',`SELECT (SELECT count(*) FROM customers WHERE id='${customer}')+(SELECT count(*) FROM recipients WHERE id='${recipient}');`).trim()!=='0')throw Error('Customer or recipient remains')
console.log('Verified: all three approved records absent.')
