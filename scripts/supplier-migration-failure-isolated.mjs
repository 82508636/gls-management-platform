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
const env={...process.env,LTFT_SOURCE_WRITES_STOPPED:'true',LTFT_DESTINATION_WRITES_STOPPED:'true',LTFT_SOURCE_JDBC_URL:`jdbc:postgresql://catalog-postgres:5432/${source.POSTGRES_DB}`,LTFT_SOURCE_USER:source.POSTGRES_USER,LTFT_SOURCE_PASSWORD:source.POSTGRES_PASSWORD,LTFT_SUPPLIER_JDBC_URL:`jdbc:postgresql://supplier-postgres:5432/${supplierDb}`,LTFT_SUPPLIER_USER:supplier.POSTGRES_USER,LTFT_SUPPLIER_PASSWORD:supplier.POSTGRES_PASSWORD,LTFT_PRICING_JDBC_URL:`jdbc:postgresql://pricing-postgres:5432/${pricingDb}`,LTFT_PRICING_USER:pricing.POSTGRES_USER,LTFT_PRICING_PASSWORD:pricing.POSTGRES_PASSWORD}
const keys=Object.keys(env).filter(k=>k.startsWith('LTFT_SOURCE_')||k.startsWith('LTFT_DESTINATION_')||k.startsWith('LTFT_SUPPLIER_')||k.startsWith('LTFT_PRICING_'))
const mount=fileURLToPath(new URL('../tools/pricing-data-migrator/target/',import.meta.url)).replace(/[\\/]$/,'')
const args=['run','--rm','--network','gls-management-platform-test_default','--mount',`type=bind,source=${mount},target=/migrator,readonly`,...keys.flatMap(k=>['-e',k]),'eclipse-temurin:21-jre','java','-cp','/migrator/pricing-data-migrator-0.0.1-SNAPSHOT.jar:/migrator/dependency/*','pt.glsmanagement.migration.SupplierAndFeeMigrator']
const failed=spawnSync('docker',args,{cwd:root,env,encoding:'utf8',timeout:120000,maxBuffer:1024*1024})
assert.notEqual(failed.status,0,'A divergência de esquema tem de impedir o sucesso.')
assert((failed.stderr??'').includes('Supplier copy may be committed but fee copy failed'),`Falha não identificada: ${failed.error?.message??failed.stderr}`)
assert.equal(sql('supplier-postgres',supplier,supplierDb,"select count(*) from suppliers where id='22222222-2222-4222-8222-222222222222'"),'1','Fornecedor já confirmado no destino parcial.')
assert.equal(sql('pricing-postgres',pricing,pricingDb,'select count(*) from additional_fees'),'0','Taxas devem ser revertidas.')
assert.equal(sql('supplier-postgres',supplier,supplierDb,"select count(*) from pg_trigger where tgname in ('supplier_address_history_trigger','supplier_certificate_history_trigger','supplier_edit_history_trigger') and tgenabled='O'"),'3','Triggers devem continuar ativos.')
assert.equal(sql('catalog-postgres',source,source.POSTGRES_DB,"select count(*) from suppliers where id='22222222-2222-4222-8222-222222222222'"),'1','A origem mantém-se intacta.')
console.log('PASS: falha após commit de fornecedores detetada; taxas revertidas, triggers ativos e origem intacta; não encaminhar tráfego.')

// The schema fault is specific to this fresh disposable test database. Remove
// only that injected empty column, never a column from a working database.
sql('pricing-postgres',pricing,pricingDb,'alter table additional_fees drop column injected_fault')
const recoveryEnv={...env,LTFT_DESTINATION_WRITES_STOPPED:'true'}
const recoveryKeys=[...new Set([...keys,'LTFT_DESTINATION_WRITES_STOPPED'])]
const recoveryArgs=['run','--rm','--network','gls-management-platform-test_default','--mount',`type=bind,source=${mount},target=/migrator,readonly`,...recoveryKeys.flatMap(k=>['-e',k]),'eclipse-temurin:21-jre','java','-cp','/migrator/pricing-data-migrator-0.0.1-SNAPSHOT.jar:/migrator/dependency/*','pt.glsmanagement.migration.SupplierPartialRecovery']
const recover=(variables=recoveryEnv)=>spawnSync('docker',recoveryArgs,{cwd:root,env:variables,encoding:'utf8',timeout:120000,maxBuffer:1024*1024})
function blocked(result,reason){assert.notEqual(result.status,0,reason);assert.equal(sql('pricing-postgres',pricing,pricingDb,'select count(*) from additional_fees'),'0','Bloqueio não deve copiar taxas.')}
const notStopped={...recoveryEnv,LTFT_DESTINATION_WRITES_STOPPED:'false'}
blocked(recover(notStopped),'Recusar sem confirmação de paragem de escritas no destino.')
sql('supplier-postgres',supplier,supplierDb,"update suppliers set created_by='failure-recovery-test' where id='22222222-2222-4222-8222-222222222222'")
const changed=recover();blocked(changed,'Recusar fornecedor divergente.')
assert((changed.stderr??'').includes('Row contents differ: suppliers'),'Divergência dos fornecedores deve ser identificada.')
sql('supplier-postgres',supplier,supplierDb,"update suppliers set created_by='teste' where id='22222222-2222-4222-8222-222222222222' and created_by='failure-recovery-test'")
const sequence=sql('catalog-postgres',source,source.POSTGRES_DB,"select last_value::text || '|' || is_called::text from supplier_code_seq").split('|')
assert(/^\d+$/.test(sequence[0])&&['true','false'].includes(sequence[1]),'Estado da sequência de teste inesperado.')
sql('supplier-postgres',supplier,supplierDb,`select setval('supplier_code_seq',${sequence[0]} + 1,true)`)
const wrongSequence=recover();blocked(wrongSequence,'Recusar sequência divergente.')
assert((wrongSequence.stderr??'').includes('Sequence differs: supplier_code_seq'),'Bloqueio deve identificar a sequência.')
sql('supplier-postgres',supplier,supplierDb,`select setval('supplier_code_seq',${sequence[0]},${sequence[1]})`)
sql('supplier-postgres',supplier,supplierDb,'alter table supplier_addresses disable trigger supplier_address_history_trigger')
const trigger=recover();blocked(trigger,'Recusar trigger de auditoria desativado.')
assert((trigger.stderr??'').includes('Supplier audit triggers'),'Bloqueio deve identificar os triggers.')
sql('supplier-postgres',supplier,supplierDb,'alter table supplier_addresses enable trigger supplier_address_history_trigger')
sql('supplier-postgres',supplier,supplierDb,'alter table suppliers disable trigger supplier_edit_history_trigger')
const editTrigger=recover();blocked(editTrigger,'Recusar trigger de histórico geral desativado.')
assert((editTrigger.stderr??'').includes('Supplier audit triggers'),'Bloqueio deve identificar o trigger de histórico geral.')
sql('supplier-postgres',supplier,supplierDb,'alter table suppliers enable trigger supplier_edit_history_trigger')
sql('catalog-postgres',source,source.POSTGRES_DB,'alter table suppliers disable trigger supplier_edit_history_trigger')
const sourceEditTrigger=recover();blocked(sourceEditTrigger,'Recusar trigger de histórico geral desativado na origem.')
assert((sourceEditTrigger.stderr??'').includes('Supplier audit triggers'),'Bloqueio deve identificar o trigger da origem.')
sql('catalog-postgres',source,source.POSTGRES_DB,'alter table suppliers enable trigger supplier_edit_history_trigger')
const originalEditFunction=sql('supplier-postgres',supplier,supplierDb,"select pg_get_functiondef('record_supplier_edit()'::regprocedure)")
assert(originalEditFunction.includes('record_supplier_edit'),'Função original de auditoria esperada na base descartável.')
sql('supplier-postgres',supplier,supplierDb,'create or replace function record_supplier_edit() returns trigger language plpgsql as $$ begin return new; end $$')
const changedEditFunction=recover();blocked(changedEditFunction,'Recusar função do histórico geral divergente.')
assert((changedEditFunction.stderr??'').includes('Supplier audit triggers'),'Bloqueio deve identificar a função divergente.')
sql('supplier-postgres',supplier,supplierDb,originalEditFunction)
sql('supplier-postgres',supplier,supplierDb,"insert into request_operations(owner_id,operation_key,fingerprint,permissions,state,created_at) values ('test-owner','recovery-test-only','test-fingerprint','test-permissions','UNKNOWN',now())")
const ledger=recover();blocked(ledger,'Recusar registo de idempotência no destino.')
assert((ledger.stderr??'').includes('Idempotency ledger is not empty'),'Bloqueio deve identificar o ledger.')
sql('supplier-postgres',supplier,supplierDb,"delete from request_operations where owner_id='test-owner' and operation_key='recovery-test-only'")
const resumed=recover();assert.equal(resumed.status,0,`Retoma isolada falhou: ${resumed.stderr||resumed.stdout}`)
assert(resumed.stdout.includes('RECOVERY_VERIFIED'))
assert.equal(sql('pricing-postgres',pricing,pricingDb,"select count(*) from additional_fees where id='33333333-3333-4333-8333-333333333333'"),'1','Taxa recuperada.')
const repeated=recover();assert.equal(repeated.status,0,`Verificação repetida falhou: ${repeated.stderr||repeated.stdout}`)
assert.equal(sql('pricing-postgres',pricing,pricingDb,"select count(*) from additional_fees where id='33333333-3333-4333-8333-333333333333'"),'1','Retoma repetida não duplica taxas.')
sql('pricing-postgres',pricing,pricingDb,"update additional_fees set created_by='recovery-destination-change' where id='33333333-3333-4333-8333-333333333333'")
const changedFee=recover();assert.notEqual(changedFee.status,0,'Destino de taxas divergente não pode ser sobrescrito.')
assert((changedFee.stderr??'').includes('Row contents differ: additional_fees'),'A divergência de taxas deve ser identificada.')
assert.equal(sql('pricing-postgres',pricing,pricingDb,"select created_by from additional_fees where id='33333333-3333-4333-8333-333333333333'"),'recovery-destination-change','A retoma nunca deve substituir taxas existentes.')
console.log('PASS: retoma offline bloqueia divergências e escritas não paradas; recupera taxas e aceita repetição sem duplicação.')

// A separate pricing database models the real case: unrelated reservations
// already exist in pricing, while the supplier copy and its reservations
// committed before the fee copy failed. Everything here is disposable.
const pricingResumeDb=`pricing_resume_${suffix}`
const pricingSchema=execFileSync('docker',['exec',service('pricing-postgres'),'pg_dump','-U',pricing.POSTGRES_USER,'-d',pricing.POSTGRES_DB,'--schema-only'],{cwd:root,stdio:['ignore','pipe','pipe'],maxBuffer:100*1024*1024})
docker(['exec',service('pricing-postgres'),'createdb','-U',pricing.POSTGRES_USER,pricingResumeDb])
docker(['exec','-i',service('pricing-postgres'),'psql','-U',pricing.POSTGRES_USER,'-d',pricingResumeDb,'-v','ON_ERROR_STOP=1'],{input:pricingSchema})
const reservation="('recovery-owner','legacy-key','legacy-fingerprint','legacy-permissions','EXPIRED','2020-01-01T00:00:00Z')"
const fields='(owner_id,operation_key,fingerprint,permissions,state,created_at)'
sql('catalog-postgres',source,source.POSTGRES_DB,`insert into request_operations ${fields} values ${reservation}`)
sql('supplier-postgres',supplier,supplierDb,`insert into request_operations ${fields} values ${reservation}`)
sql('pricing-postgres',pricing,pricingResumeDb,`insert into request_operations ${fields} values ('existing-owner','pricing-key','existing-fingerprint','existing-permissions','UNKNOWN','2020-01-01T00:00:00Z')`)
const optEnv={...recoveryEnv,LTFT_PRICING_JDBC_URL:`jdbc:postgresql://pricing-postgres:5432/${pricingResumeDb}`,LTFT_LEGACY_LEDGER_TRANSFER:'EXPIRED_RESERVATIONS',LTFT_ACK_PSEUDONYMIZED_LEDGER:'true',LTFT_ACK_SERVICE_CLOCKS_SYNCED:'true'}
const optKeys=[...new Set([...recoveryKeys,'LTFT_LEGACY_LEDGER_TRANSFER','LTFT_ACK_PSEUDONYMIZED_LEDGER','LTFT_ACK_SERVICE_CLOCKS_SYNCED'])]
const optArgs=['run','--rm','--network','gls-management-platform-test_default','--mount',`type=bind,source=${mount},target=/migrator,readonly`,...optKeys.flatMap(k=>['-e',k]),'eclipse-temurin:21-jre','java','-cp','/migrator/pricing-data-migrator-0.0.1-SNAPSHOT.jar:/migrator/dependency/*','pt.glsmanagement.migration.SupplierPartialRecovery']
const recoverOpt=()=>spawnSync('docker',optArgs,{cwd:root,env:optEnv,encoding:'utf8',timeout:120000,maxBuffer:1024*1024})
sql('pricing-postgres',pricing,pricingResumeDb,`insert into request_operations ${fields} values ('recovery-owner','legacy-key','conflicting-fingerprint','legacy-permissions','UNKNOWN','2020-01-01T00:00:00Z')`)
const collision=recoverOpt();assert.notEqual(collision.status,0,'Uma colisão de reservas tem de bloquear a retoma.')
assert.equal(sql('pricing-postgres',pricing,pricingResumeDb,'select count(*) from additional_fees'),'0','Colisão não deve copiar taxas.')
assert.equal(sql('pricing-postgres',pricing,pricingResumeDb,"select fingerprint from request_operations where owner_id='existing-owner' and operation_key='pricing-key'"),'existing-fingerprint','Reserva anterior de preços não pode ser alterada.')
sql('pricing-postgres',pricing,pricingResumeDb,"delete from request_operations where owner_id='recovery-owner' and operation_key='legacy-key' and fingerprint='conflicting-fingerprint'")
const optResumed=recoverOpt();assert.equal(optResumed.status,0,`Retoma opt-in falhou: ${optResumed.stderr||optResumed.stdout}`)
assert.equal(sql('pricing-postgres',pricing,pricingResumeDb,'select count(*) from additional_fees'),'1')
assert.equal(sql('pricing-postgres',pricing,pricingResumeDb,"select count(*) from request_operations where owner_id='recovery-owner' and operation_key='legacy-key' and state='EXPIRED' and response_body is null"),'1')
assert.equal(sql('pricing-postgres',pricing,pricingResumeDb,"select fingerprint from request_operations where owner_id='existing-owner' and operation_key='pricing-key'"),'existing-fingerprint')
const optRepeat=recoverOpt();assert.equal(optRepeat.status,0,`Repetição opt-in falhou: ${optRepeat.stderr||optRepeat.stdout}`)
assert.equal(sql('pricing-postgres',pricing,pricingResumeDb,'select count(*) from request_operations'),'2','Repetição não pode duplicar reservas.')
console.log('PASS: retoma opt-in preserva reservas de preços, recusa colisões e é repetível após commit.')

// Exercise the actual opt-in migrator and recovery together, rather than only
// synthesizing a partially copied supplier database. New schemas are created
// inside the already verified disposable PostgreSQL containers.
const combinedSupplierDb=`supplier_combined_${suffix}`,combinedPricingDb=`pricing_combined_${suffix}`
for(const [name,dbEnv,newDb] of [['supplier-postgres',supplier,combinedSupplierDb],['pricing-postgres',pricing,combinedPricingDb]]){
 const schema=execFileSync('docker',['exec',service(name),'pg_dump','-U',dbEnv.POSTGRES_USER,'-d',dbEnv.POSTGRES_DB,'--schema-only'],{cwd:root,stdio:['ignore','pipe','pipe'],maxBuffer:100*1024*1024})
 docker(['exec',service(name),'createdb','-U',dbEnv.POSTGRES_USER,newDb])
 docker(['exec','-i',service(name),'psql','-U',dbEnv.POSTGRES_USER,'-d',newDb,'-v','ON_ERROR_STOP=1'],{input:schema})
}
sql('pricing-postgres',pricing,combinedPricingDb,`insert into request_operations ${fields} values ('combined-owner','preexisting-pricing','keep-fingerprint','keep-permissions','UNKNOWN','2020-01-01T00:00:00Z')`)
sql('pricing-postgres',pricing,combinedPricingDb,'alter table additional_fees add column injected_combined_fault integer')
const combinedEnv={...optEnv,LTFT_SUPPLIER_JDBC_URL:`jdbc:postgresql://supplier-postgres:5432/${combinedSupplierDb}`,LTFT_PRICING_JDBC_URL:`jdbc:postgresql://pricing-postgres:5432/${combinedPricingDb}`}
const combinedMigrationArgs=[...optArgs.slice(0,-1),'pt.glsmanagement.migration.SupplierAndFeeMigrator']
const combinedFailure=spawnSync('docker',combinedMigrationArgs,{cwd:root,env:combinedEnv,encoding:'utf8',timeout:120000,maxBuffer:1024*1024})
assert.notEqual(combinedFailure.status,0,'A falha opt-in de preços deve impedir o sucesso global.')
assert((combinedFailure.stderr??'').includes('Supplier copy may be committed but fee copy failed'),'A falha deve indicar o estado parcial.')
assert.equal(sql('supplier-postgres',supplier,combinedSupplierDb,"select count(*) from suppliers where id='22222222-2222-4222-8222-222222222222'"),'1','Fornecedor confirmado antes da falha.')
assert.equal(sql('supplier-postgres',supplier,combinedSupplierDb,"select count(*) from request_operations where owner_id='recovery-owner' and operation_key='legacy-key' and state='EXPIRED' and response_body is null"),'1','Reserva confirmada com o fornecedor.')
assert.equal(sql('pricing-postgres',pricing,combinedPricingDb,'select count(*) from additional_fees'),'0','Taxas revertidas na falha.')
assert.equal(sql('pricing-postgres',pricing,combinedPricingDb,'select count(*) from request_operations'),'1','A reserva copiada não deve sobreviver ao rollback de preços.')
assert.equal(sql('catalog-postgres',source,source.POSTGRES_DB,"select count(*) from request_operations where owner_id='recovery-owner' and operation_key='legacy-key'"),'1','Reserva de origem preservada.')
sql('pricing-postgres',pricing,combinedPricingDb,'alter table additional_fees drop column injected_combined_fault')
const combinedRecovery=spawnSync('docker',optArgs,{cwd:root,env:combinedEnv,encoding:'utf8',timeout:120000,maxBuffer:1024*1024})
assert.equal(combinedRecovery.status,0,`Retoma após falha real opt-in falhou: ${combinedRecovery.stderr||combinedRecovery.stdout}`)
assert.equal(sql('pricing-postgres',pricing,combinedPricingDb,'select count(*) from additional_fees'),'1','Taxa copiada na retoma.')
assert.equal(sql('pricing-postgres',pricing,combinedPricingDb,"select count(*) from request_operations where owner_id='combined-owner' and operation_key='preexisting-pricing' and fingerprint='keep-fingerprint' and state='UNKNOWN'"),'1','Reserva anterior de preços mantida.')
assert.equal(sql('pricing-postgres',pricing,combinedPricingDb,"select count(*) from request_operations where owner_id='recovery-owner' and operation_key='legacy-key' and state='EXPIRED' and response_body is null"),'1','Reserva antiga recuperada sem resposta.')
const combinedRepeated=spawnSync('docker',optArgs,{cwd:root,env:combinedEnv,encoding:'utf8',timeout:120000,maxBuffer:1024*1024})
assert.equal(combinedRepeated.status,0,`Repetição da retoma opt-in falhou: ${combinedRepeated.stderr||combinedRepeated.stdout}`)
assert.equal(sql('pricing-postgres',pricing,combinedPricingDb,'select count(*) from request_operations'),'2','A repetição não duplica reservas.')
console.log('PASS: falha real do migrador opt-in, rollback parcial e retoma idempotente com reservas preexistentes.')
