// Reference only: Eurostat postal points do not confirm GLS delivery coverage.
import {execFileSync,spawnSync} from 'node:child_process'
import {Readable} from 'node:stream'
import {createInterface} from 'node:readline'
import {fileURLToPath} from 'node:url'
import assert from 'node:assert/strict'
const target=process.argv[2]
if(!['isolated','work'].includes(target))throw new Error('Indique isolated ou work.')
const root=fileURLToPath(new URL('../',import.meta.url)),project=target==='isolated'?'gls-management-platform-test':'gls-management-platform',container=`${project}-catalog-postgres-1`
const info=JSON.parse(execFileSync('docker',['inspect',container],{cwd:root,encoding:'utf8',stdio:['ignore','pipe','pipe']}))[0]
assert.equal(info.Config.Labels['com.docker.compose.project'],project);assert.equal(info.Config.Labels['com.docker.compose.service'],'catalog-postgres');assert(info.State.Running)
if(target==='isolated')assert(Object.prototype.hasOwnProperty.call(info.HostConfig.Tmpfs??{},'/var/lib/postgresql/data'),'A base de teste deve usar armazenamento temporário.')
const url='https://gisco-services.ec.europa.eu/distribution/v2/pcode/csv/PCODE_PT_2025_4326.csv',response=await fetch(url,{signal:AbortSignal.timeout(600000)})
assert.equal(response.status,200,'Download Eurostat')
const rows=createInterface({input:Readable.fromWeb(response.body),crlfDelay:Infinity}),nl=new Set(),gr=new Set();let header=true
for await(const line of rows){
 if(header){assert(line.startsWith('POSTCODE,CNTR_ID,'),'Formato inesperado');header=false;continue}
 let m=line.match(/^"?([0-9]{3})\s?([0-9]{2})"?,EL,/);if(m){gr.add(m[1]+m[2]);continue}
 m=line.match(/^"?([1-9][0-9]{3})\s?([A-Z]{2})"?,NL,/);if(m)nl.add(m[1]+m[2])
}
assert(gr.size>=100&&gr.size<=50000,`Dados gregos incompletos ou inesperados: ${gr.size}`)
assert(nl.size>=100000&&nl.size<=1000000,`Dados neerlandeses incompletos ou inesperados: ${nl.size}`)
const data=[...gr].map(code=>`GR\t${code}`).concat([...nl].map(code=>`NL\t${code}`))
const sql=['BEGIN;','CREATE TEMP TABLE gisco_postal_stage(country varchar(2), postal_code varchar(24),PRIMARY KEY(country,postal_code)) ON COMMIT DROP;','COPY gisco_postal_stage(country,postal_code) FROM STDIN;',...data,'\\.',"DELETE FROM european_postal_reference WHERE country IN ('GR','NL') AND source='Eurostat GISCO 2025';",`INSERT INTO european_postal_reference(country,postal_code,source,source_url) SELECT country,postal_code,'Eurostat GISCO 2025','${url}' FROM gisco_postal_stage ON CONFLICT(country,postal_code) DO NOTHING;`,'COMMIT;',''].join('\n')
const result=spawnSync('docker',['exec','-i',container,'psql','-U','catalog','-d','catalog','-v','ON_ERROR_STOP=1','-q'],{cwd:root,input:sql,encoding:'utf8',timeout:180000,maxBuffer:1024*1024})
if(result.status!==0)throw new Error(`Importação revertida: ${result.error?.message??result.stderr}`)
console.log(`Importados GR=${gr.size} NL=${nl.size} como referência Eurostat 2025; não é cobertura GLS confirmada.`)
