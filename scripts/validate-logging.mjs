import {execFileSync} from 'node:child_process'
import {fileURLToPath} from 'node:url'
const root=fileURLToPath(new URL('../',import.meta.url))
const compose=process.env.COMPOSE_FILE ? ['compose'] : ['compose','-f','compose.yaml','-f','compose.dev.yaml']
for (const [service,...args] of [
 ['loki','-config.file=/etc/loki/config.yml','-verify-config=true'],
 ['alloy','validate','/etc/alloy/config.alloy'],
 ['log-socket-proxy','haproxy','-c','-f','/usr/local/etc/haproxy/haproxy.cfg'],
]) {
 execFileSync('docker',[...compose,'--profile','logging','run','--rm','--no-deps',service,...args],{cwd:root,stdio:'inherit',timeout:60000})
 console.log('PASS '+service+' configuration')
}
