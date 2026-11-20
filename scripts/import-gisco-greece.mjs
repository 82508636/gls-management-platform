// Imports the Greek subset as postal reference, never as confirmed GLS coverage.
import {execFileSync,spawnSync} from 'node:child_process'
import {Readable} from 'node:stream'
import {createInterface} from 'node:readline'
import {fileURLToPath} from 'node:url'
import assert from 'node:assert/strict'
const target=process.argv[2]
if(!['isolated','work'].includes(target))throw new Error('Indique isolated ou work.')
const root=fileURLToPath(new URL('../',import.meta.url))
const project=target==='isolated'?'gls-management-platform-test':'gls-management-platform'
const container=`${project}-catalog-postgres-1`
const info=JSON.parse(execFileSync('docker',['inspect',container],{cwd:root,encoding:'utf8',stdio:['ignore','pipe','pipe']}))[0]
assert.equal(info.Config.Labels['com.docker.compose.project'],project)
assert.equal(info.Config.Labels['com.docker.compose.service'],'catalog-postgres')
assert(info.State.Running)
if(target==='isolated')assert(Object.prototype.hasOwnProperty.call(info.HostConfig.Tmpfs??{},'/var/lib/postgresql/data'),'A base de teste deve usar armazenamento temporário.')
const source='https://gisco-services.ec.europa.eu/distribution/v2/pcode/csv/PCODE_PT_2025_4326.csv'
const response=await fetch(source,{signal:AbortSignal.timeout(600000)})
assert.equal(response.status,200,'Download Eurostat')
const rows=createInterface({input:Readable.fromWeb(response.body),crlfDelay:Infinity})
let header=true;const codes=new Set()
for await(const line of rows){
 if(header){assert(line.startsWith('POSTCODE,CNTR_ID,'),'Formato inesperado');header=false;continue}
 const match=line.match(/^"?([0-9]{3})\s?([0-9]{2})"?,EL,/)
 if(match)codes.add(match[1]+match[2])
}
assert(codes.size>=100&&codes.size<=50000,`Dados gregos incompletos ou inesperados: ${codes.size}`)
const sql=['BEGIN;','CREATE TEMP TABLE greek_postal_stage(postal_code varchar(24) PRIMARY KEY) ON COMMIT DROP;','COPY greek_postal_stage(postal_code) FROM STDIN;',...codes,'\\.',`DELETE FROM european_postal_reference WHERE country='GR' AND source='Eurostat GISCO 2025';`,`INSERT INTO european_postal_reference(country,postal_code,source,source_url) SELECT 'GR',postal_code,'Eurostat GISCO 2025','${source}' FROM greek_postal_stage ON CONFLICT(country,postal_code) DO NOTHING;`,'COMMIT;',''].join('\n')
const run=spawnSync('docker',['exec','-i',container,'psql','-U','catalog','-d','catalog','-v','ON_ERROR_STOP=1','-q'],{cwd:root,input:sql,encoding:'utf8',timeout:120000,maxBuffer:1024*1024})
if(run.status!==0)throw new Error(`Importação revertida: ${run.error?.message??run.stderr}`)
console.log(`Importados ${codes.size} códigos gregos como referência Eurostat 2025; cobertura GLS não verificada.`)
