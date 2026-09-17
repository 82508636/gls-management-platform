// Synthetic transport/privacy test, not a substitute for authenticated application E2E.
import assert from 'node:assert/strict'
import {execFileSync} from 'node:child_process'
import {readFileSync} from 'node:fs'
import {randomUUID} from 'node:crypto'
import {fileURLToPath} from 'node:url'
const root=fileURLToPath(new URL('../',import.meta.url))
const project=process.env.COMPOSE_PROJECT_NAME ?? 'gls-management-platform'
assert(/^[a-z0-9-]+$/.test(project))
const token=Buffer.from('ltft-admin:'+readFileSync(new URL('../.secrets/'+(project==='gls-management-platform-test'?'grafana-test-admin-password':'grafana-admin-password'),import.meta.url),'utf8').trim()).toString('base64')
async function api(path) {
 const r=await fetch('http://127.0.0.1:3000'+path,{headers:{Authorization:'Basic '+token},signal:AbortSignal.timeout(15000)})
 if(!r.ok) throw Object.assign(new Error('Grafana API HTTP '+r.status),{status:r.status})
 return r.json()
}
const id='obs-'+randomUUID(), name='ltft-log-check-'+randomUUID()
const sensitive='fake-secret-'+randomUUID()
let created=false
try {
 for(const uid of ['ltft-alerts','ltft-logs']) assert((await api('/api/dashboards/uid/'+uid)).meta.provisioned)
 assert((await api('/api/datasources/uid/ltft-loki')).url==='http://loki:3100')
 const line='INFO request.completed traceId='+id+' scope=api method=GET status=200 durationMs=1 error=none'
 const containerId=execFileSync('docker',['run','-d','--name',name,'--memory','32m','--cpus','0.1',
 '--label','com.docker.compose.project='+project,'--label','com.docker.compose.service=customer-service',
 '--network',project+'_default','--entrypoint','/bin/sh','prom/prometheus:v3.13.3',
 '-c','for i in $(seq 1 90); do echo "'+line+'"; echo "password='+sensitive+'"; echo "'+line+' password='+sensitive+'"; sleep 1; done'],{cwd:root,stdio:'pipe',encoding:'utf8'}).trim()
 created=true
 let found=false
 for(let attempt=0;attempt<30;attempt++) {
  const query=encodeURIComponent('{service="customer-service"}')
  let result
  try {result=await api('/api/datasources/proxy/uid/ltft-loki/loki/api/v1/query_range?query='+query+'&limit=500')}
  catch(e) {
   if(![502,503].includes(e.status)) throw e
   await new Promise(r=>setTimeout(r,2000)); continue
  }
  const text=JSON.stringify(result)
  assert(!text.includes(sensitive),'Sensitive test sentinel reached Loki')
  if(text.includes(id)) {
   for(const item of result.data.result) assert.deepEqual(Object.keys(item.stream).sort(),['level','service'])
   found=true; break
  }
  await new Promise(r=>setTimeout(r,2000))
 }
 assert(found,'Synthetic event not found in Loki within 60 seconds')
 // Socket access is a separate internal network; explicit read-only endpoint allowlist.
 for(const path of ['/containers/'+containerId+'/archive','/containers/'+containerId+'/exec','/info']) {
  let denied=false
  try {execFileSync('docker',['run','--rm','--network',project+'_log-control','--entrypoint','/bin/wget',
    'prom/prometheus:v3.13.3','-S','-O','/dev/null','http://log-socket-proxy:2375'+path],{stdio:'pipe',timeout:15000})}
  catch(e) {denied=/403/.test(String(e.stderr))}
  assert(denied,'Socket proxy did not reject '+path)
 }
 console.log('PASS provisioned dashboards, automatic log transport, correlation lookup, safe fields and socket ACL')
} finally {
 if(created) execFileSync('docker',['rm','-f',name],{stdio:'pipe'})
}
