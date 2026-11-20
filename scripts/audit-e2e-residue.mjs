import {execFileSync} from 'node:child_process'
const compose=['compose','-f','compose.yaml','-f','compose.dev.yaml']
const config=JSON.parse(execFileSync('docker',[...compose,'config','--format','json'],{encoding:'utf8'}))
function query(service,sql){const env=config.services[service].environment;return execFileSync('docker',[...compose,'exec','-T',service,'psql','-U',env.POSTGRES_USER,'-d',env.POSTGRES_DB,'-v','ON_ERROR_STOP=1','-At','-c',sql],{encoding:'utf8'})}
for(const [service,tables] of Object.entries({'catalog-postgres':['operational_services','billing_zones','service_groups','suppliers','supplier_categories','additional_fees'],'pricing-postgres':['pricing_plans'],'customer-postgres':['customers','recipients'],'shipment-postgres':['shipments','collection_requests']})){
 for(const table of tables){
 const result=query(service,`SELECT row_to_json(t)::text FROM ${table} t WHERE row_to_json(t)::text ~* '(SHIP_E2E_|E2E_AGENCY_|e2e-)';`)
 console.log(service,table,result||'(none)')
 }
}
