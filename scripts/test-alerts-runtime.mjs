// Controlled failure on synthetic containers only. Existing microservices are never stopped.
import assert from 'node:assert/strict'
import {execFileSync} from 'node:child_process'
import {readFileSync,writeFileSync,mkdirSync} from 'node:fs'
import {randomUUID} from 'node:crypto'
import {fileURLToPath} from 'node:url'
import {join} from 'node:path'
const root=fileURLToPath(new URL('../',import.meta.url))
const project=process.env.COMPOSE_PROJECT_NAME ?? 'gls-management-platform'
assert(/^[a-z0-9-]+$/.test(project))
const suffix=randomUUID(), target='ltft-alert-target-'+suffix, collector='ltft-alert-collector-'+suffix
const uid='obs-'+suffix
const dir=join(root,'work','monitoring-tests',suffix)
mkdirSync(dir,{recursive:true})
const token=Buffer.from('ltft-admin:'+readFileSync(join(root,'.secrets',project==='gls-management-platform-test'?'grafana-test-admin-password':'grafana-admin-password'),'utf8').trim()).toString('base64')
async function api(path,method='GET',body) {
 const response=await fetch('http://127.0.0.1:3000'+path,{method,headers:{Authorization:'Basic '+token,'Content-Type':'application/json'},body:body?JSON.stringify(body):undefined,signal:AbortSignal.timeout(10000)})
 if(!response.ok) throw new Error('Grafana HTTP '+response.status)
 return response.json()
}
function docker(...args) {return execFileSync('docker',args,{cwd:root,stdio:'pipe',encoding:'utf8',timeout:20000})}
writeFileSync(join(dir,'target.json'),JSON.stringify({scrape_configs:[]}))
const rule=readFileSync(join(root,'infra/prometheus/alerts.yml.template'),'utf8')
 .replaceAll('@FOR@','5m').replaceAll('@DOWN_FOR@','3s').replaceAll('@ERROR@','0.05').replaceAll('@LATENCY@','2').replaceAll('@MEMORY@','0.9').replaceAll('@RATE@','0.1').replace('interval: 30s','interval: 1s')
writeFileSync(join(dir,'rules.yml'),rule)
writeFileSync(join(dir,'collector.json'),JSON.stringify({global:{scrape_interval:'1s',scrape_timeout:'1s',evaluation_interval:'1s'},rule_files:['/fixture/rules.yml'],scrape_configs:[{job_name:'ltft-services',static_configs:[{targets:[target+':9090'],labels:{service:'synthetic-test'}}]}]}))
const created=[]
let datasource
async function waitFor(query,predicate) {
 for(let attempt=0;attempt<30;attempt++) {
  try {
   const result=await api('/api/datasources/proxy/uid/'+uid+'/api/v1/query?query='+encodeURIComponent(query))
   if(predicate(result.data.result)) return
  } catch {}
  await new Promise(r=>setTimeout(r,1000))
 }
 throw new Error('Timed out: '+query)
}
try {
 for(const [name,file] of [[target,'target.json'],[collector,'collector.json']]) {
  docker('run','-d','--name',name,'--network',project+'_default','--memory','128m','--cpus','0.25',
   '-v',dir+':/fixture:ro','--tmpfs','/prometheus:uid=65534,gid=65534,size=32m','prom/prometheus:v3.13.3','--config.file=/fixture/'+file,'--storage.tsdb.path=/prometheus')
  created.push(name)
 }
 const result=await api('/api/datasources','POST',{name:uid,uid,type:'prometheus',access:'proxy',url:'http://'+collector+':9090'})
 datasource=result.datasource.uid
 await waitFor('up{service="synthetic-test"}',r=>r.length===1&&r[0].value[1]==='1')
 docker('stop','-t','2',target)
 await waitFor('ALERTS{service="synthetic-test",alertname="LTFTServiceDown",alertstate="firing"}',r=>r.length===1)
 const dashboard=await api('/api/dashboards/uid/ltft-alerts')
 assert(dashboard.dashboard.panels[0].targets[0].expr.includes('ALERTS{'))
 docker('start',target)
 await waitFor('up{service="synthetic-test"}',r=>r.length===1&&r[0].value[1]==='1')
 await waitFor('ALERTS{service="synthetic-test",alertname="LTFTServiceDown"}',r=>r.length===0)
 console.log('PASS controlled synthetic failure, firing alert queried through Grafana and recovery')
} finally {
 try {
  if(datasource) await api('/api/datasources/uid/'+datasource,'DELETE')
 } finally {
  for(const name of created) docker('rm','-f',name)
 }
}
