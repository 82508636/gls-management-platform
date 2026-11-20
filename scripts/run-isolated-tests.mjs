import {spawnSync} from 'node:child_process'
import {fileURLToPath} from 'node:url'
import {assertTestIsolation} from './assert-test-isolation.mjs'

const root=fileURLToPath(new URL('../',import.meta.url))
const suites=[
 {name:'Falhas de comunicação e repetição de escrita (simuladas)',script:'scripts/write-recovery-check.mjs',isolated:false},
 {name:'Falhas de leitura (simuladas)',script:'scripts/read-recovery-check.mjs',isolated:false},
 {name:'Cálculo dos dados de peso (unitário)',script:'scripts/us07-weight-input-check.mjs',isolated:false},
 {name:'Permissões e sessões (E2E)',script:'scripts/test-local-platform.mjs',isolated:true},
 {name:'Circuito de envio US18, preços e edição concorrente (E2E)',script:'scripts/us08-integration-check.mjs',isolated:true},
 {name:'Gravação e duplicação após falhas de comunicação (E2E)',script:'scripts/us01-integration-check.mjs',isolated:true},
]
let isolated=false,reason=''
try{assertTestIsolation();isolated=true}catch(e){reason=(e instanceof Error?e.message:String(e))}
const results=[]
for(const suite of suites){
 if(suite.isolated&&!isolated){results.push({name:suite.name,status:'NÃO EXECUTADO',reason});continue}
 const child=spawnSync(process.execPath,[suite.script],{cwd:root,env:process.env,encoding:'utf8',timeout:600000})
 if(child.stdout)process.stdout.write(child.stdout)
 if(child.stderr)process.stderr.write(child.stderr)
 results.push({name:suite.name,status:!child.error&&child.status===0?'APROVADO':'FALHADO',reason:child.error?.message||(!child.status?'':`Código ${child.status}`)})
}
console.log('\nResumo dos testes:')
for(const result of results)console.log(`${result.status} — ${result.name}${result.reason?' — '+result.reason:''}`)
const counts=Object.fromEntries(['APROVADO','FALHADO','NÃO EXECUTADO'].map(status=>[status,results.filter(result=>result.status===status).length]))
console.log(`Aprovados: ${counts.APROVADO}; falhados: ${counts.FALHADO}; não executados: ${counts['NÃO EXECUTADO']}.`)
process.exit(counts.FALHADO?1:counts['NÃO EXECUTADO']?2:0)
