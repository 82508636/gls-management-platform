// Isolated PostgreSQL regression tests. No application containers or volumes are modified.
import {execFileSync} from 'node:child_process'
import {readFileSync} from 'node:fs'
import {randomBytes} from 'node:crypto'
import assert from 'node:assert/strict'
const name=`ltft-agency-test-${randomBytes(6).toString('hex')}`
const docker=(args,input)=>execFileSync('docker',args,{input,encoding:'utf8',stdio:['pipe','pipe','pipe'],timeout:60000})
const sql=text=>docker(['exec','-i',name,'psql','-U','postgres','-v','ON_ERROR_STOP=1','-At'],text).trim()
const migration=(service,file)=>readFileSync(new URL(`../services/${service}/src/main/resources/db/migration/${file}`,import.meta.url),'utf8')
const customerBefore=migration('customer-service','V1__create_customer_domain.sql')
const customerAfter=migration('customer-service','V2__unify_ltft_agency.sql')
const workforceBefore=migration('workforce-service','V1__create_reference_catalogs.sql')
const workforceTables=migration('workforce-service','V2__collaborators.sql')
const workforceAfter=migration('workforce-service','V3__unify_ltft_agency.sql')
const catalogBefore=['V1__create_catalog_domain.sql','V2__additional_fees.sql','V3__suppliers.sql','V4__supplier_category_defaults.sql'].map(f=>migration('catalog-service',f)).join('\n')
const catalogAfter=migration('catalog-service','V5__unify_ltft_agency.sql')
const customerFixture=`
INSERT INTO customers(id,customer_code,shipping_name,agency,address,postal_code,locality,country,vat_number,vat_key,customer_type,created_at,updated_at)
VALUES ('10000000-0000-0000-0000-000000000001','100001','One','LTFT01','Street','1000-001','City','PT','1','PT:1','COMPANY',now(),now()),
('20000000-0000-0000-0000-000000000001','200001','Two','LTFT02','Street','1000-001','City','PT','2','PT:2','COMPANY',now(),now());
INSERT INTO recipients(id,deduplication_key,code,designation,address,postal_code,locality,country,created_at,updated_at,last_used_at)
VALUES(gen_random_uuid(),'test','200009','Existing recipient','Street','1000-001','City','PT',now(),now(),now());
UPDATE customer_code_counters SET next_number=5;`
const catalogFixture=`
INSERT INTO service_groups(id,designation,created_at,created_by,updated_at,updated_by) VALUES('TEST','Test',now(),'test',now(),'test');
INSERT INTO operational_services(id,code,designation,group_id,transport_type,urgency,price_calculation_rule,sales_calculation_rule,vat_mode,created_at,created_by,updated_at,updated_by)
VALUES ('10000000-0000-0000-0000-000000000001','TEST','Test','TEST','SMALL_VOLUMES',1,'WEIGHT','DEFAULT','AUTO',now(),'test',now(),'test');
INSERT INTO operational_service_blocked_agencies VALUES('10000000-0000-0000-0000-000000000001','LTFT01'),('10000000-0000-0000-0000-000000000001','LTFT02');
INSERT INTO suppliers(id,code,category_id,vat_country,data,created_at,created_by,updated_at,updated_by)
SELECT gen_random_uuid(),1,id,'PT','{"shortName":"GLS Taipas","billingAgency":"LTFT02","authorizedAgencies":["LTFT01","LTFT02"],"notes":"Keep LTFT01 as free text"}',now(),'test',now(),'test' FROM supplier_categories LIMIT 1;`
const workforceFixture=`
INSERT INTO collaborators(id,code,full_name,account_profile_id,agency,active,details,created_at,created_by,updated_at,updated_by)
VALUES(gen_random_uuid(),'COL-000001','Test','DRIVER','LTFT02',true,'{"notes":"Unchanged"}',now(),'test',now(),'test');`
try {
  docker(['run','--rm','-d','--name',name,'--memory','256m','--cpus','1','-e',`POSTGRES_PASSWORD=${randomBytes(24).toString('hex')}`,'postgres:16-alpine'])
  for(let i=0;;i++) {
    try {docker(['exec',name,'pg_isready','-U','postgres']);break} catch(error) {if(i===80)throw error;await new Promise(r=>setTimeout(r,250))}
  }
  for(const populated of [false,true]) {
    for(const [kind,before,fixture,after] of [
      ['customer',customerBefore,customerFixture,customerAfter],
      ['workforce',workforceBefore+'\n'+workforceTables,workforceFixture,workforceAfter],
      ['catalog',catalogBefore,catalogFixture,catalogAfter]]) {
      const schema=`${kind}_${populated?'populated':'fresh'}`
      sql(`CREATE SCHEMA ${schema}; SET search_path TO ${schema}; ${before}\n${populated?fixture:''}\nBEGIN;${after}\nCOMMIT;`)
      const query=q=>sql(`SET search_path TO ${schema};${q}`).replace(/^SET\s*/,'')
      if(kind==='customer') {
        assert.equal(query("SELECT next_number FROM customer_code_counters WHERE agency='LTFT';"),populated?'200010':'1')
        assert.equal(query("SELECT count(*) FROM customer_code_counters;"),'1')
        if(populated) {
          assert.equal(query("SELECT string_agg(customer_code,',' ORDER BY customer_code) FROM customers WHERE agency='LTFT';"),'100001,200001')
          assert.equal(query("SELECT code FROM recipients;"),'200009')
          assert.throws(()=>query("UPDATE customers SET agency='LTFT01';"))
        }
        query("UPDATE customer_code_counters SET next_number=999999 WHERE agency='LTFT';")
        assert.equal(query("UPDATE customer_code_counters SET next_number=next_number+1 WHERE agency='LTFT' AND next_number<=999999 RETURNING next_number-1;").split('\n')[0],'999999')
        assert.equal(query("UPDATE customer_code_counters SET next_number=next_number+1 WHERE agency='LTFT' AND next_number<=999999 RETURNING next_number-1;"),'UPDATE 0')
        if(!populated) {
          query("UPDATE customer_code_counters SET next_number=1 WHERE agency='LTFT';")
          const seed=readFileSync(new URL('./seed-local-fake-customers.sql',import.meta.url),'utf8')
          query(seed);query(seed)
          assert.equal(query("SELECT count(*) FROM customers WHERE agency='LTFT';"),'200')
          assert.equal(query("SELECT count(DISTINCT customer_code) FROM customers;"),'200')
          console.log('PASS local seed: LTFT only, repeat does not delete or duplicate customers')
        }
      }
      if(kind==='workforce' && populated) {
        assert.equal(query("SELECT agency||':'||(details->>'notes') FROM collaborators;"),'LTFT:Unchanged')
        assert.throws(()=>query("UPDATE collaborators SET agency='LTFT02';"))
      }
      if(kind==='catalog' && populated) {
        assert.equal(query("SELECT count(*) FROM operational_service_blocked_agencies WHERE agency='LTFT';"),'1')
        assert.equal(query("SELECT data->>'billingAgency' FROM suppliers;"),'LTFT')
        assert.equal(query("SELECT data->'authorizedAgencies' FROM suppliers;"),'["LTFT"]')
        assert.equal(query("SELECT data->>'shortName' FROM suppliers;"),'GLS Taipas')
        assert.equal(query("SELECT data->>'notes' FROM suppliers;"),'Keep LTFT01 as free text')
        assert.equal(query("SELECT version FROM suppliers;"),'1')
        assert.throws(()=>query("UPDATE suppliers SET data=jsonb_set(data,'{billingAgency}','\"LTFT02\"');"))
      }
      console.log(`PASS ${schema}: migration and invariants`)
    }
  }
} finally {
  assert(/^ltft-agency-test-[a-f0-9]{12}$/.test(name))
  docker(['rm','-f','-v',name])
}
