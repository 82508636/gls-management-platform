// Destructive to disposable test data only: refuses to run unless the complete
// cutover test topology, temporary databases and isolated network are verified.
import {assertTestIsolation} from './assert-test-isolation.mjs'
import {execFileSync,spawnSync} from 'node:child_process'
import {readFileSync} from 'node:fs'
import {randomBytes} from 'node:crypto'
import {fileURLToPath} from 'node:url'
import assert from 'node:assert/strict'
process.env.LTFT_TEST_SUPPLIER_CUTOVER='1'
assertTestIsolation()
const root=fileURLToPath(new URL('../',import.meta.url))
const compose=['compose','-f','compose.yaml','-f','compose.test.yaml','-f','compose.supplier-split.test.yaml','-f','compose.supplier-cutover.test.yaml']
const config=JSON.parse(execFileSync('docker',[...compose,'config','--format','json'],{cwd:root,encoding:'utf8',stdio:['ignore','pipe','pipe']}))
assert.equal(config.name,'gls-management-platform-test')
const container=service=>`gls-management-platform-test-${service}-1`
const run=(args,options={})=>execFileSync('docker',args,{cwd:root,encoding:'utf8',stdio:[options.input===undefined?'ignore':'pipe','pipe','pipe'],...options})
const source=config.services['catalog-postgres'].environment, pricing=config.services['pricing-postgres'].environment, supplier=config.services['supplier-postgres'].environment
const sql=(service,env,query)=>run(['exec',container(service),'psql','-U',env.POSTGRES_USER,'-d',env.POSTGRES_DB,'-At','-v','ON_ERROR_STOP=1','-c',query]).trim()
const fake='22222222-2222-4222-8222-222222222222'
const fixtureCount=sql('catalog-postgres',source,`select count(*) from suppliers where id='${fake}'`)
assert(['0','1'].includes(fixtureCount),'Estado inesperado da fixture.')
if(fixtureCount==='1')assert.equal(sql('catalog-postgres',source,`select count(*) from suppliers where id='${fake}' and created_by='teste'`),'1','Recusa substituir dados que não sejam da fixture.')
assert.equal(sql('supplier-postgres',supplier,'select count(*) from suppliers'),'0','O destino de fornecedores não está vazio.')
assert.equal(sql('pricing-postgres',pricing,'select count(*) from additional_fees'),'0','O destino de taxas não está vazio.')
const fixture=readFileSync(new URL('../tools/pricing-data-migrator/testdata/supplier-fee-fixture.sql',import.meta.url))
if(fixtureCount==='0')run(['exec','-i',container('catalog-postgres'),'psql','-U',source.POSTGRES_USER,'-d',source.POSTGRES_DB,'-v','ON_ERROR_STOP=1'],{input:fixture})
assert.equal(sql('catalog-postgres',source,`select count(*) from suppliers where id='${fake}'`),'1','A fixture deve existir na origem isolada.')
console.log('PASS: dados fictícios criados apenas na origem temporária.')
// Take and actually restore an archive into a separate disposable database.
const dump=execFileSync('docker',['exec',container('catalog-postgres'),'pg_dump','-U',source.POSTGRES_USER,'-d',source.POSTGRES_DB,'-Fc'],{cwd:root,stdio:['ignore','pipe','pipe'],maxBuffer:100*1024*1024})
const restoreDatabase=`split_restore_${randomBytes(6).toString('hex')}`
run(['exec',container('catalog-postgres'),'createdb','-U',source.POSTGRES_USER,restoreDatabase])
run(['exec','-i',container('catalog-postgres'),'pg_restore','-U',source.POSTGRES_USER,'-d',restoreDatabase,'--exit-on-error'],{input:dump})
const restored={...source,POSTGRES_DB:restoreDatabase}
for(const table of ['suppliers','supplier_invoices','supplier_payments','supplier_payment_allocations','supplier_documents','additional_fees'])assert.equal(sql('catalog-postgres',source,`select count(*) from ${table}`),sql('catalog-postgres',restored,`select count(*) from ${table}`),`Backup: ${table}`)
assert.equal(sql('catalog-postgres',source,`select md5(encode(content,'hex')) from supplier_documents where supplier_id='${fake}'`),sql('catalog-postgres',restored,`select md5(encode(content,'hex')) from supplier_documents where supplier_id='${fake}'`),'Backup: anexo')
console.log('PASS: backup restaurado noutra base temporária, incluindo anexo e movimentos.')
// Quiesce the only application writers before copying. Database containers stay running.
run([...compose,'stop','api-gateway','catalog-service','pricing-service','supplier-service'])
const environment={...process.env,LTFT_SOURCE_WRITES_STOPPED:'true',LTFT_SOURCE_JDBC_URL:`jdbc:postgresql://catalog-postgres:5432/${source.POSTGRES_DB}`,LTFT_SOURCE_USER:source.POSTGRES_USER,LTFT_SOURCE_PASSWORD:source.POSTGRES_PASSWORD,LTFT_SUPPLIER_JDBC_URL:`jdbc:postgresql://supplier-postgres:5432/${supplier.POSTGRES_DB}`,LTFT_SUPPLIER_USER:supplier.POSTGRES_USER,LTFT_SUPPLIER_PASSWORD:supplier.POSTGRES_PASSWORD,LTFT_PRICING_JDBC_URL:`jdbc:postgresql://pricing-postgres:5432/${pricing.POSTGRES_DB}`,LTFT_PRICING_USER:pricing.POSTGRES_USER,LTFT_PRICING_PASSWORD:pricing.POSTGRES_PASSWORD}
const keys=Object.keys(environment).filter(k=>k.startsWith('LTFT_SOURCE_')||k.startsWith('LTFT_SUPPLIER_')||k.startsWith('LTFT_PRICING_'))
const mount=fileURLToPath(new URL('../tools/pricing-data-migrator/target/',import.meta.url)).replace(/[\\/]$/,'')
const args=['run','--rm','--network','gls-management-platform-test_default','--mount',`type=bind,source=${mount},target=/migrator,readonly`,...keys.flatMap(k=>['-e',k]),'eclipse-temurin:21-jre','java','-cp','/migrator/pricing-data-migrator-0.0.1-SNAPSHOT.jar:/migrator/dependency/*','pt.glsmanagement.migration.SupplierAndFeeMigrator']
function migrate(){return spawnSync('docker',args,{cwd:root,env:environment,encoding:'utf8',timeout:120000,maxBuffer:1024*1024})}
const testKey='cutover-ledger-test-only-0001'
sql('catalog-postgres',source,`insert into request_operations(owner_id,operation_key,fingerprint,permissions,state,created_at) values ('test-owner','${testKey}','test-fingerprint','test-permissions','UNKNOWN',now()) on conflict do nothing`)
assert.equal(sql('catalog-postgres',source,`select count(*) from request_operations where owner_id='test-owner' and operation_key='${testKey}' and fingerprint='test-fingerprint'`),'1')
const blocked=migrate();assert.notEqual(blocked.status,0,'Registos de idempotência têm de bloquear o corte.')
assert((blocked.stderr??'').includes('idempotency ledger is not empty'),`O bloqueio deve indicar a causa: ${blocked.error?.message??blocked.stderr??'sem detalhes'}`)
assert.equal(sql('supplier-postgres',supplier,'select count(*) from suppliers'),'0','O bloqueio não deve copiar fornecedores.')
sql('catalog-postgres',source,`delete from request_operations where owner_id='test-owner' and operation_key='${testKey}'`)
console.log('PASS: corte recusado sem alterar o destino quando existem registos de idempotência.')
const first=migrate();if(first.status!==0)throw new Error(`Migração isolada falhou: ${first.stderr||first.stdout}`)
assert(first.stdout.includes('MIGRATION_COPIED_AND_VERIFIED'))
const second=migrate();assert.notEqual(second.status,0,'Uma segunda cópia não deve substituir dados existentes.')
assert.equal(sql('supplier-postgres',supplier,`select count(*) from suppliers where id='${fake}'`),'1')
assert.equal(sql('pricing-postgres',pricing,"select count(*) from additional_fees where id='33333333-3333-4333-8333-333333333333'"),'1')
assert.equal(sql('catalog-postgres',source,`select count(*) from suppliers where id='${fake}'`),'1')
console.log('PASS: migração e reconciliação por tabela; origem preservada; repetição recusada.')
console.log('NOT_RUN: circuito autenticado pós-migração, falhas entre commits, idempotência e recuperação de backup real.')
