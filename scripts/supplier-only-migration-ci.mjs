// CI-only migration rehearsal. Refuses to run unless every database is isolated.
import {assertTestIsolation} from './assert-test-isolation.mjs'
import {execFileSync,spawnSync} from 'node:child_process'
import {fileURLToPath} from 'node:url'
import {readFileSync} from 'node:fs'
import assert from 'node:assert/strict'

assert.equal(process.env.CI,'true')
assert.equal(process.env.LTFT_TEST_SUPPLIER_CUTOVER,'empty')
assertTestIsolation()
const root=fileURLToPath(new URL('../',import.meta.url))
const container=service=>`gls-management-platform-test-${service}-1`
const docker=(args,options={})=>execFileSync('docker',args,{cwd:root,stdio:[options.input===undefined?'ignore':'pipe','pipe','pipe'],...options})
const sql=(service,user,database,query)=>docker(['exec',container(service),'psql','-U',user,'-d',database,'-v','ON_ERROR_STOP=1','-Atc',query],{encoding:'utf8'}).trim()
assert.equal(sql('catalog-postgres','catalog','catalog','select count(*) from suppliers'),'0')
assert.equal(sql('supplier-postgres','supplier','supplier','select count(*) from suppliers'),'0')
assert.equal(sql('supplier-postgres','supplier','supplier','select count(*) from request_operations'),'0')
docker(['exec','-i',container('catalog-postgres'),'psql','-U','catalog','-d','catalog','-v','ON_ERROR_STOP=1'],{input:readFileSync(new URL('../tools/pricing-data-migrator/testdata/supplier-fee-fixture.sql',import.meta.url))})
sql('catalog-postgres','catalog','catalog',"insert into request_operations(owner_id,operation_key,fingerprint,permissions,state,created_at) values ('ci-fixture','legacy-test-only','test','test','EXPIRED','2020-01-01')")
const config=JSON.parse(docker(['compose','-f','compose.yaml','-f','compose.test.yaml','-f','compose.supplier-split.test.yaml','-f','compose.supplier-empty-cutover.test.yaml','config','--format','json'],{encoding:'utf8'}))
const source=config.services['catalog-postgres'].environment,target=config.services['supplier-postgres'].environment
docker(['compose','stop','api-gateway','catalog-service','supplier-service'])
const env={...process.env,LTFT_SOURCE_WRITES_STOPPED:'true',LTFT_DESTINATION_WRITES_STOPPED:'true',LTFT_LEGACY_GUARD_REQUIRED:'true',
 LTFT_SOURCE_JDBC_URL:'jdbc:postgresql://catalog-postgres:5432/catalog',LTFT_SOURCE_USER:source.POSTGRES_USER,LTFT_SOURCE_PASSWORD:source.POSTGRES_PASSWORD,
 LTFT_SUPPLIER_JDBC_URL:'jdbc:postgresql://supplier-postgres:5432/supplier',LTFT_SUPPLIER_USER:target.POSTGRES_USER,LTFT_SUPPLIER_PASSWORD:target.POSTGRES_PASSWORD}
const keys=Object.keys(env).filter(k=>k.startsWith('LTFT_SOURCE_')||k.startsWith('LTFT_DESTINATION_')||k.startsWith('LTFT_SUPPLIER_')||k==='LTFT_LEGACY_GUARD_REQUIRED')
const mount=fileURLToPath(new URL('../tools/pricing-data-migrator/target/',import.meta.url)).replace(/[\\/]$/,'')
const args=['run','--rm','--network','gls-management-platform-test_default','--mount',`type=bind,source=${mount},target=/migrator,readonly`,...keys.flatMap(k=>['-e',k]),'eclipse-temurin:21-jre','java','-cp','/migrator/pricing-data-migrator-0.0.1-SNAPSHOT.jar:/migrator/dependency/*','pt.glsmanagement.migration.SupplierOnlyMigrator']
function migrate(extra={}){return spawnSync('docker',args,{cwd:root,env:{...env,...extra},encoding:'utf8',timeout:120000,maxBuffer:1024*1024})}
assert.notEqual(migrate({LTFT_LEGACY_GUARD_REQUIRED:'false'}).status,0,'A confirmação da proteção é obrigatória.')
assert.equal(sql('supplier-postgres','supplier','supplier','select count(*) from suppliers'),'0')
const result=migrate();assert.equal(result.status,0,`Migração isolada falhou: ${result.stderr}`)
assert.match(result.stdout,/SUPPLIERS_COPIED_AND_VERIFIED/)
assert.equal(sql('catalog-postgres','catalog','catalog',"select count(*) from suppliers where id='22222222-2222-4222-8222-222222222222'"),'1')
assert.equal(sql('supplier-postgres','supplier','supplier',"select count(*) from suppliers where id='22222222-2222-4222-8222-222222222222'"),'1')
assert.equal(sql('supplier-postgres','supplier','supplier',"select count(*) from supplier_certificates where supplier_id='22222222-2222-4222-8222-222222222222'"),'1')
assert.equal(sql('supplier-postgres','supplier','supplier','select count(*) from request_operations'),'0','Não copiar reservas.')
assert.equal(sql('catalog-postgres','catalog','catalog',"select count(*) from request_operations where owner_id='ci-fixture' and operation_key='legacy-test-only'"),'1')
assert.equal(sql('catalog-postgres','catalog','catalog',"select count(*) from additional_fees where code='TESTE'"),'1','Taxa da origem preservada.')
assert.notEqual(migrate().status,0,'Uma repetição não pode substituir dados no destino.')
console.log('PASS: fornecedores, certificado e UUIDs migrados; origem, taxa e reserva antiga preservadas; repetição recusada.')
