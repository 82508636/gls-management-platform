// CI-only, disposable database and network must be verified before any write.
import {assertTestIsolation} from './assert-test-isolation.mjs'
import {execFileSync} from 'node:child_process'
import {readFileSync,writeFileSync} from 'node:fs'
import {join} from 'node:path'
import assert from 'node:assert/strict'

assert.equal(process.env.CI,'true','Exclusivo da CI descartável.')
assert.equal(process.env.LTFT_TEST_SUPPLIER_CUTOVER,'empty','Exige o cenário de fornecedores vazios.')
assert.ok(process.env.RUNNER_TEMP,'Diretório temporário do runner obrigatório.')
assertTestIsolation()
const container='gls-management-platform-test-catalog-postgres-1'
const fixture='b5c20cf0-5e8e-4e56-a960-c08ea3b1a300'
const tables=['billing_zones','billing_zone_postal_codes','postal_code_reference','european_postal_reference']
const dir=process.env.RUNNER_TEMP, archive=join(dir,'ltft-test-zones.dump'), baseline=join(dir,'ltft-test-zones.json')
const docker=(args,options={})=>execFileSync('docker',args,{stdio:[options.input===undefined?'ignore':'pipe','pipe','pipe'],maxBuffer:128*1024*1024,...options})
const sql=(database,query)=>docker(['exec',container,'psql','-U','catalog','-d',database,'-v','ON_ERROR_STOP=1','-Atc',query],{encoding:'utf8'}).trim()
const digest=database=>Object.fromEntries(tables.map(table=>[table,sql(database,`SELECT count(*)::text || ':' || md5(COALESCE(string_agg(to_jsonb(t)::text, E'\\n' ORDER BY to_jsonb(t)::text),'')) FROM ${table} t`)]))

if(process.argv[2]==='prepare'){
  assert.equal(sql('catalog',`SELECT count(*) FROM billing_zones WHERE id='${fixture}' OR code='CI_ZONE_PRESERVE'`),'0')
  sql('catalog',`INSERT INTO billing_zones(id,code,designation,zone_type,country,active,created_at,created_by,updated_at,updated_by) VALUES ('${fixture}','CI_ZONE_PRESERVE','Zona fictícia de teste','DESTINATION_POSTAL_CODES','PT',true,now(),'ci',now(),'ci'); INSERT INTO billing_zone_postal_codes VALUES ('${fixture}','4820'); INSERT INTO postal_code_reference(country,postal_code,region,source) VALUES ('PT','4820-001','CONTINENTAL','ci-fixture') ON CONFLICT DO NOTHING; INSERT INTO european_postal_reference(country,postal_code,source,source_url) VALUES ('FR','75001','ci-fixture','https://example.test') ON CONFLICT DO NOTHING;`)
  const data=digest('catalog')
  assert.notEqual(data.billing_zone_postal_codes.split(':')[0],'0','A fixture de zona é obrigatória.')
  writeFileSync(baseline,JSON.stringify(data),{mode:0o600})
  const backup=docker(['exec',container,'pg_dump','-U','catalog','-d','catalog','-Fc',...tables.flatMap(t=>['-t',`public.${t}`])])
  writeFileSync(archive,backup,{mode:0o600})
  console.log('PASS: amostra fictícia e cópia de zonas geradas exclusivamente na base temporária.')
}else if(process.argv[2]==='verify'){
  const expected=JSON.parse(readFileSync(baseline,'utf8'))
  assert.deepEqual(digest('catalog'),expected,'As zonas ou referências de origem foram alteradas.')
  const restore='supplier_zones_restore_ci'
  assert.equal(sql('catalog',`SELECT count(*) FROM pg_database WHERE datname='${restore}'`),'0','A base de restauro deve ser nova.')
  docker(['exec',container,'createdb','-U','catalog',restore])
  docker(['exec','-i',container,'pg_restore','-U','catalog','-d',restore,'--exit-on-error'],{input:readFileSync(archive)})
  assert.deepEqual(digest(restore),expected,'O restauro de zonas não coincide com a origem.')
  assert.equal(sql(restore,`SELECT count(*) FROM billing_zone_postal_codes WHERE billing_zone_id='${fixture}' AND postal_code_pattern='4820'`),'1')
  console.log('PASS: zonas e referências preservadas e restauradas numa segunda base temporária.')
}else throw new Error('Use prepare ou verify.')
