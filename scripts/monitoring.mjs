// Only named monitoring containers are changed. Never down / rm / delete volumes.
import {execFileSync} from 'node:child_process'
import {fileURLToPath} from 'node:url'
const root=fileURLToPath(new URL('../',import.meta.url))
const compose=process.env.COMPOSE_FILE ? ['compose'] : ['compose','-f','compose.yaml','-f','compose.dev.yaml']
const action=process.argv[2] ?? 'status'
const metrics=['prometheus','grafana'], logs=['loki','log-socket-proxy','alloy']
const services=process.argv.includes('--logs') ? [...metrics,...logs] : metrics
function docker(args, capture=false) {
 return execFileSync('docker',[...compose,'--profile','monitoring','--profile','logging',...args],
 {cwd:root,encoding:'utf8',stdio:capture?'pipe':'inherit',timeout:120000})
}
switch(action) {
 case 'start':
  execFileSync(process.execPath,['scripts/init-grafana-secrets.mjs',...(JSON.parse(docker(['config','--format','json'],true)).name==='gls-management-platform-test'?['--test']:[])],{cwd:root,stdio:'inherit'})
  docker(['up','-d','--no-deps',...services]); break
 case 'stop': docker(['stop',...services]); break
 case 'status': docker(['ps','-a',...services]); break
 case 'sample': {
  const ids=docker(['ps','-q',...services],true).trim().split(/\s+/).filter(Boolean)
  if(!ids.length) throw new Error('No monitoring containers running')
  execFileSync('docker',['stats','--no-stream','--format','{{.Name}} CPU={{.CPUPerc}} Memory={{.MemUsage}} Percent={{.MemPerc}}',...ids],{stdio:'inherit'})
  break
 }
 default: throw new Error('Use start|stop|status|sample [--logs]')
}
