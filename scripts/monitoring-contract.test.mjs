import {test} from 'node:test'
import assert from 'node:assert/strict'
import {readFileSync} from 'node:fs'
import {execFileSync} from 'node:child_process'
import {fileURLToPath} from 'node:url'
const root=fileURLToPath(new URL('../',import.meta.url))
const read=p=>readFileSync(new URL('../'+p,import.meta.url),'utf8')
const compose=process.env.COMPOSE_FILE?['compose']:['compose','-f','compose.yaml','-f','compose.dev.yaml']
const config=JSON.parse(execFileSync('docker',[...compose,'--profile','monitoring','--profile','logging','config','--format','json'],{cwd:root,encoding:'utf8'}))
test('optional profiles cannot become application dependencies',()=>{
 const optional=['prometheus','grafana','loki','alloy','log-socket-proxy']
 for(const name of ['prometheus','grafana']) assert(config.services[name].profiles.includes('monitoring'))
 for(const name of ['loki','alloy','log-socket-proxy']) assert.deepEqual(config.services[name].profiles,['logging'])
 for(const [name,s] of Object.entries(config.services)) if(!optional.includes(name)) {
  assert(!Object.keys(s.depends_on??{}).some(d=>optional.includes(d)),name)
  assert(!JSON.stringify(s.logging??{}).includes('loki'),name)
 }
})
test('collector access is internal, bounded and not privileged',()=>{
 for(const name of ['loki','alloy','log-socket-proxy']) {
  const s=config.services[name]
  assert(!s.ports?.length,name)
  assert(s.read_only && s.cap_drop.includes('ALL') && s.security_opt.includes('no-new-privileges:true'),name)
  assert(s.mem_limit>0 && Number(s.cpus)>0 && s.pids_limit>0,name)
  assert(!s.privileged,name)
 }
 assert(config.networks['log-control'].internal)
 assert(!config.services.alloy.volumes.some(v=>v.source.includes('docker.sock')))
 assert.deepEqual(Object.keys(config.services['log-socket-proxy'].networks),['log-control'])
 assert(config.services.loki.tmpfs.some(p=>p.startsWith('/loki:size=128m')))
})
test('Loki only indexes low-cardinality labels and only emits reviewed events',()=>{
 const alloy=read('infra/alloy/config.alloy')
 assert.match(alloy,/values = \["service", "level"\]/)
 assert.match(alloy,/stage\.output\s*\{\s*source = "safe"/)
 assert.match(alloy,/stage\.drop/)
 assert(!/target_label = "traceId"/.test(alloy))
 assert.match(read('infra/loki/config.yml'),/retention_period: 24h/)
})
test('stable provisioned dashboards and configurable alerts',()=>{
 const ids=['ltft-overview','ltft-alerts','ltft-logs']
 for(const id of ids) assert.equal(JSON.parse(read('infra/grafana/dashboards/'+id+'.json')).uid,id)
 for(const key of ['ALERT_FOR','ALERT_DOWN_FOR','ALERT_ERROR_RATIO','ALERT_LATENCY_SECONDS','ALERT_MEMORY_RATIO','ALERT_MIN_REQUEST_RATE']) assert(config.services.prometheus.environment[key])
 assert(!read('scripts/monitoring.mjs').includes("docker(['down'"))
})
