// CI-only rehearsal: source databases must be disposable Compose tmpfs mounts.
// It never connects to, stops or changes development volumes.
import assert from 'node:assert/strict'
import {execFileSync,spawnSync} from 'node:child_process'
import {randomBytes} from 'node:crypto'
import {assertTestIsolation} from './assert-test-isolation.mjs'

assert.equal(process.env.CI,'true','Rehearsal is restricted to CI')
assert.equal(process.env.LTFT_TEST_SUPPLIER_CUTOVER,'empty')
assertTestIsolation()
const services=['pickup','customer','workforce','identity','catalog','pricing','shipment','supplier']
const runtime=process.env.LTFT_TEST_SHARED_PREPARE==='1'
const name=runtime?'gls-management-platform-test-shared-postgres-1':`ltft-shared-rehearsal-${randomBytes(8).toString('hex')}`
const password='synthetic-rehearsal-only'
const docker=(args,options={})=>execFileSync('docker',args,{encoding:'utf8',stdio:['ignore','pipe','pipe'],maxBuffer:256*1024*1024,...options})
const target=(args,options={})=>docker(['exec',name,...args],options)
const sql=(container,user,db,query)=>docker(['exec',container,'psql','-X','-v','ON_ERROR_STOP=1','-U',user,'-d',db,'-Atc',query]).trim()
const digestSql=`DO $$ DECLARE r record; d text; n bigint; BEGIN
 CREATE TEMP TABLE check_data (kind text, object_name text, rows_count bigint, digest text) ON COMMIT DROP;
 FOR r IN SELECT schemaname,tablename FROM pg_tables WHERE schemaname NOT LIKE 'pg_%' AND schemaname <> 'information_schema' ORDER BY 1,2 LOOP
  EXECUTE format('SELECT count(*), coalesce(md5(string_agg(md5(row_to_json(t)::text), '''' ORDER BY md5(row_to_json(t)::text))), md5('''')) FROM %I.%I t',r.schemaname,r.tablename) INTO n,d;
  INSERT INTO check_data VALUES ('table',r.schemaname||'.'||r.tablename,n,d);
 END LOOP;
 FOR r IN SELECT sequence_schema,sequence_name FROM information_schema.sequences ORDER BY 1,2 LOOP
  EXECUTE format('SELECT last_value::text || '':'' || is_called::text FROM %I.%I',r.sequence_schema,r.sequence_name) INTO d;
  INSERT INTO check_data VALUES ('sequence',r.sequence_schema||'.'||r.sequence_name,0,d);
 END LOOP;
 RAISE NOTICE 'DIGEST:%', coalesce((SELECT jsonb_agg(to_jsonb(x) ORDER BY kind,object_name)::text FROM check_data x),'[]');
 END $$;`
// Return the complete digest, without printing table contents or credentials.
function fullDigest(container,user,db){
 const result=spawnSync('docker',['exec',container,'psql','-X','-v','ON_ERROR_STOP=1','-U',user,'-d',db,'-c',digestSql],{encoding:'utf8',stdio:['ignore','pipe','pipe'],maxBuffer:16*1024*1024})
 assert.equal(result.status,0,`Digest query failed for ${db}: ${result.stderr}`)
 const match=result.stderr.match(/NOTICE:\s+DIGEST:(.+)/)
 assert(match,`Missing digest for ${db}`)
 return JSON.parse(match[1])
}
let created=false,success=false
try {
 // Freeze all application writers only after verifying the test topology.
 docker(['compose','stop','api-gateway','pickup-service','workforce-service','pricing-service','shipment-service','supplier-service','catalog-service','customer-service','identity-service'])
 if(runtime){
  assert.equal(process.env.COMPOSE_PROJECT_NAME,'gls-management-platform-test')
  assert(!process.env.COMPOSE_FILE.includes('compose.dev.yaml'))
  process.env.COMPOSE_FILE+=':compose.shared-postgres.test.yaml'
  docker(['compose','up','-d','--wait','shared-postgres'])
 }else docker(['run','-d','--name',name,'--label','ltft.rehearsal=disposable','--network','none','--memory','1g','--tmpfs','/var/lib/postgresql/data:rw,size=768m','-e',`POSTGRES_PASSWORD=${password}`,'postgres:16-alpine'])
 created=true
 let ready=false
 for(let i=0;i<60;i++){try{target(['pg_isready','-U','postgres']);ready=true;break}catch{await new Promise(r=>setTimeout(r,1000))}}
 assert(ready,'Disposable shared PostgreSQL did not start')
 for(const service of services){
  const source=`gls-management-platform-test-${service}-postgres-1`
  target(['psql','-X','-v','ON_ERROR_STOP=1','-U','postgres','-c',`CREATE ROLE ${service} LOGIN PASSWORD '${password}'`])
  target(['createdb','-U','postgres','-O',service,service])
  target(['psql','-X','-v','ON_ERROR_STOP=1','-U','postgres','-c',`REVOKE CONNECT ON DATABASE ${service} FROM PUBLIC`])
  const archive=execFileSync('docker',['exec',source,'pg_dump','-U',service,'-d',service,'-Fc','--no-owner','--no-acl'],{maxBuffer:256*1024*1024})
  execFileSync('docker',['exec','-i',name,'pg_restore','-U',service,'-d',service,'--exit-on-error','--no-owner','--no-acl'],{input:archive,stdio:['pipe','pipe','pipe'],maxBuffer:32*1024*1024})
  assert.equal(sql(source,service,service,"SELECT count(*) FROM information_schema.tables WHERE table_schema='public'"),sql(name,'postgres',service,"SELECT count(*) FROM information_schema.tables WHERE table_schema='public'"),`${service}: schema`)
  assert.deepEqual(fullDigest(name,service,service),fullDigest(source,service,service),`${service}: row contents and sequences`)
  const auth=target(['env',`PGPASSWORD=${password}`,'psql','-h','127.0.0.1','-U',service,'-d',service,'-Atc','SELECT current_database()']).trim()
  assert.equal(auth,service)
  console.log(`PASS: ${service}: schema, row contents and sequences match; separate role authenticated`)
 }
 for(const service of services){
  const other=services[(services.indexOf(service)+1)%services.length]
  assert.throws(()=>target(['env',`PGPASSWORD=${password}`,'psql','-h','127.0.0.1','-U',service,'-d',other,'-Atc','SELECT 1']),'cross-database access must be denied')
 }
 console.log('PASS: cross-database connections denied; source test volumes remain untouched.')
 console.log('Shared PostgreSQL memory (CI temporary databases): '+docker(['stats','--no-stream','--format','{{.MemUsage}}',name]).trim())
 if(runtime){
  docker(['compose','stop',...services.map(s=>`${s}-postgres`)])
  console.log('PASS: original disposable databases stopped; shared test instance retained for integration.')
 }
 success=true
} finally {
 if(created&&(!runtime||!success)){
  const label=docker(['inspect','--format',runtime?'{{index .Config.Labels "com.docker.compose.project"}}':'{{index .Config.Labels "ltft.rehearsal"}}',name]).trim()
  assert.equal(label,runtime?'gls-management-platform-test':'disposable')
  docker(['rm','-f',name])
 }
}
