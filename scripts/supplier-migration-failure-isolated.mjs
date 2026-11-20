// Fault injection against fresh disposable databases in the isolated test project.
import {assertTestIsolation} from './assert-test-isolation.mjs'
import {execFileSync,spawnSync} from 'node:child_process'
import {randomBytes} from 'node:crypto'
import {fileURLToPath} from 'node:url'
import assert from 'node:assert/strict'
process.env.LTFT_TEST_SUPPLIER_CUTOVER='1'
assertTestIsolation()
const root=fileURLToPath(new URL('../',import.meta.url)),compose=['compose','-f','compose.yaml','-f','compose.test.yaml','-f','compose.supplier-split.test.yaml','-f','compose.supplier-cutover.test.yaml']
const config=JSON.parse(execFileSync('docker',[...compose,'config','--format','json'],{cwd:root,encoding:'utf8',stdio:['ignore','pipe','pipe']}))
const service=name=>`gls-management-platform-test-${name}-1`
const docker=(args,options={})=>execFileSync('docker',args,{cwd:root,encoding:'utf8',stdio:[options.input===undefined?'ignore':'pipe','pipe','pipe'],...options})
const source=config.services['catalog-postgres'].environment,supplier=config.services['supplier-postgres'].environment,pricing=config.services['pricing-postgres'].environment
const sql=(serviceName,env,db,query)=>docker(['exec',service(serviceName),'psql','-U',env.POSTGRES_USER,'-d',db,'-At','-v','ON_ERROR_STOP=1','-c',query]).trim()
assert.equal(sql('catalog-postgres',source,source.POSTGRES_DB,"select count(*) from suppliers where id='22222222-2222-4222-8222-222222222222' and created_by='teste'"),'1','Fixture isolada da migração necessária.')
assert.equal(sql('catalog-postgres',source,source.POSTGRES_DB,'select count(*) from request_operations'),'0','Origem tem pedidos de idempotência; teste interrompido.')
const suffix=randomBytes(6).toString('hex'),supplierDb=`supplier_failure_${suffix}`,pricingDb=`pricing_failure_${suffix}`
for(const [name,env,newDb] of [['supplier-postgres',supplier,supplierDb],['pricing-postgres',pricing,pricingDb]]){
 const schema=execFileSync('docker',['exec',service(name),'pg_dump','-U',env.POSTGRES_USER,'-d',env.POSTGRES_DB,'--schema-only'],{cwd:root,stdio:['ignore','pipe','pipe'],maxBuffer:100*1024*1024})
 docker(['exec',service(name),'createdb','-U',env.POSTGRES_USER,newDb])
 docker(['exec','-i',service(name),'psql','-U',env.POSTGRES_USER,'-d',newDb,'-v','ON_ERROR_STOP=1'],{input:schema})
}
sql('pricing-postgres',pricing,pricingDb,'alter table additional_fees add column injected_fault integer')
// No active source writer while the migrator takes its snapshot.
docker([...compose,'stop','api-gateway','catalog-service'])
const env={...process.env,LTFT_SOURCE_WRITES_STOPPED:'true',LTFT_SOURCE_JDBC_URL:`jdbc:postgresql://catalog-postgres:5432/${source.POSTGRES_DB}`,LTFT_SOURCE_USER:source.POSTGRES_USER,LTFT_SOURCE_PASSWORD:source.POSTGRES_PASSWORD,LTFT_SUPPLIER_JDBC_URL:`jdbc:postgresql://supplier-postgres:5432/${supplierDb}`,LTFT_SUPPLIER_USER:supplier.POSTGRES_USER,LTFT_SUPPLIER_PASSWORD:supplier.POSTGRES_PASSWORD,LTFT_PRICING_JDBC_URL:`jdbc:postgresql://pricing-postgres:5432/${pricingDb}`,LTFT_PRICING_USER:pricing.POSTGRES_USER,LTFT_PRICING_PASSWORD:pricing.POSTGRES_PASSWORD}
const keys=Object.keys(env).filter(k=>k.startsWith('LTFT_SOURCE_')||k.startsWith('LTFT_SUPPLIER_')||k.startsWith('LTFT_PRICING_'))
const mount=fileURLToPath(new URL('../tools/pricing-data-migrator/target/',import.meta.url)).replace(/[\\/]$/,'')
const args=['run','--rm','--network','gls-management-platform-test_default','--mount',`type=bind,source=${mount},target=/migrator,readonly`,...keys.flatMap(k=>['-e',k]),'eclipse-temurin:21-jre','java','-cp','/migrator/pricing-data-migrator-0.0.1-SNAPSHOT.jar:/migrator/dependency/*','pt.glsmanagement.migration.SupplierAndFeeMigrator']
const failed=spawnSync('docker',args,{cwd:root,env,encoding:'utf8',timeout:120000,maxBuffer:1024*1024})
assert.notEqual(failed.status,0,'A divergência de esquema tem de impedir o sucesso.')
assert((failed.stderr??'').includes('Supplier copy may be committed but fee copy failed'),`Falha não identificada: ${failed.error?.message??failed.stderr}`)
assert.equal(sql('supplier-postgres',supplier,supplierDb,"select count(*) from suppliers where id='22222222-2222-4222-8222-222222222222'"),'1','Fornecedor já confirmado no destino parcial.')
assert.equal(sql('pricing-postgres',pricing,pricingDb,'select count(*) from additional_fees'),'0','Taxas devem ser revertidas.')
assert.equal(sql('supplier-postgres',supplier,supplierDb,"select count(*) from pg_trigger where tgname in ('supplier_address_history_trigger','supplier_certificate_history_trigger') and tgenabled='O'"),'2','Triggers devem continuar ativos.')
assert.equal(sql('catalog-postgres',source,source.POSTGRES_DB,"select count(*) from suppliers where id='22222222-2222-4222-8222-222222222222'"),'1','A origem mantém-se intacta.')
console.log('PASS: falha após commit de fornecedores detetada; taxas revertidas, triggers ativos e origem intacta; não encaminhar tráfego.')
