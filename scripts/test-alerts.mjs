import {execFileSync} from 'node:child_process'
import {readFileSync,mkdirSync,writeFileSync} from 'node:fs'
import {fileURLToPath} from 'node:url'
import {join} from 'node:path'
const root=fileURLToPath(new URL('../',import.meta.url))
const dir=join(root,'work','monitoring-tests')
mkdirSync(dir,{recursive:true})
const template=readFileSync(join(root,'infra/prometheus/alerts.yml.template'),'utf8')
const rules=template.replaceAll('@FOR@','5m').replaceAll('@DOWN_FOR@','3m')
 .replaceAll('@ERROR@','0.05').replaceAll('@LATENCY@','2').replaceAll('@MEMORY@','0.90').replaceAll('@RATE@','0.1')
writeFileSync(join(dir,'alerts.yml'),rules)
const descriptions=Object.fromEntries([...rules.matchAll(/- alert: (\w+)[\s\S]*?summary: '([^']+)'[\s\S]*?description: '([^']+)'/g)].map(([,name,summary,description])=>[name,{summary:summary.replace('{{ $labels.service }}','test'),description}]))
const firing=(name,labels={})=>({exp_labels:{service:'test',severity:name==='LTFTServiceDown'?'critical':'warning',...labels},exp_annotations:descriptions[name]})
const check=(alertname,time,fire=false,labels={})=>({alertname,eval_time:time,exp_alerts:fire?[firing(alertname,labels)]:[]})
const series=(name,values)=>({series:name,values})
const heap=value=>[
 series('jvm_memory_used_bytes{job="ltft-services",service="test",area="heap"}',value),
 series('jvm_memory_max_bytes{job="ltft-services",service="test",area="heap"}','100+0x12')]
const http=(status,increment)=>series('http_server_requests_seconds_count{job="ltft-services",service="test",uri="/api/test",status="'+status+'"}','0+'+increment+'x12')
const tests=[
 {name:'down tolerance and recovery',input_series:[series('up{job="ltft-services",service="test"}','1 0 0 0 0 1 1')],
 alert_rule_test:[check('LTFTServiceDown','2m'),check('LTFTServiceDown','4m',true,{job:'ltft-services'}),check('LTFTServiceDown','5m')]},
 {name:'startup spike suppressed',input_series:heap('95 95 50+0x10'),alert_rule_test:[check('LTFTHighHeap','10m')]},
 {name:'heap pressure',input_series:heap('95+0x12'),alert_rule_test:[check('LTFTHighHeap','6m',true)]},
 {name:'metaspace pressure',input_series:[
 series('jvm_memory_used_bytes{job="ltft-services",service="test",id="Metaspace"}','95+0x12'),
 series('jvm_memory_max_bytes{job="ltft-services",service="test",id="Metaspace"}','100+0x12')],
 alert_rule_test:[check('LTFTHighMetaspace','6m',true,{job:'ltft-services',id:'Metaspace'})]},
 {name:'error threshold',input_series:[http('200',54),http('500',6)],alert_rule_test:[check('LTFTHighErrorRate','10m',true)]},
 {name:'isolated error low traffic suppressed',input_series:[http('500',1)],alert_rule_test:[check('LTFTHighErrorRate','10m')]},
 {name:'high p95',input_series:[http('200',60),...[['1',10],['5',60],['+Inf',60]].map(([le,n])=>series('http_server_requests_seconds_bucket{job="ltft-services",service="test",uri="/api/test",le="'+le+'"}','0+'+n+'x12'))],alert_rule_test:[check('LTFTHighLatency','10m',true)]},
 {name:'missing data is not fabricated',input_series:[],alert_rule_test:Object.keys(descriptions).map(name=>check(name,'10m'))},
]
writeFileSync(join(dir,'alert-tests.json'),JSON.stringify({rule_files:['/tests/alerts.yml'],evaluation_interval:'30s',tests:tests.map(t=>({interval:'1m',...t}))}))
execFileSync('docker',['run','--rm','--memory','128m','--cpus','0.5','-v',dir+':/tests:ro','--entrypoint','/bin/promtool','prom/prometheus:v3.13.3','test','rules','/tests/alert-tests.json'],{stdio:'inherit',timeout:60000})
