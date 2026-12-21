import {test} from 'node:test'
import assert from 'node:assert/strict'
import {mkdtempSync,mkdirSync,copyFileSync,writeFileSync,readFileSync,rmSync} from 'node:fs'
import {spawnSync} from 'node:child_process'
import {join,delimiter} from 'node:path'
import {tmpdir} from 'node:os'
import {fileURLToPath} from 'node:url'

test('Windows launcher blocks unsafe legacy startup and propagates supplier mode',{skip:process.platform!=='win32'},()=>{
 const root=mkdtempSync(join(tmpdir(),'ltft-startup-policy-'))
 try{
  mkdirSync(join(root,'scripts'));mkdirSync(join(root,'bin'))
  copyFileSync(fileURLToPath(new URL('./compose-dev.cmd',import.meta.url)),join(root,'scripts','compose-dev.cmd'))
  writeFileSync(join(root,'bin','docker.cmd'),'@echo off\r\nif "%1"=="volume" exit /b %FAKE_VOLUME_STATUS%\r\necho %*\r\nexit /b %FAKE_COMPOSE_STATUS%\r\n')
  const run=(config,volume,compose)=>{
   writeFileSync(join(root,'.env'),config)
   return spawnSync('cmd.exe',['/d','/c',join(root,'scripts','compose-dev.cmd'),'up','-d'],{encoding:'utf8',env:{...process.env,PATH:join(root,'bin')+delimiter+process.env.PATH,FAKE_VOLUME_STATUS:String(volume),FAKE_COMPOSE_STATUS:String(compose)}})
  }
  let r=run('',1,0);assert.equal(r.status,0);assert.doesNotMatch(r.stdout,/supplier-empty-cutover/)
  r=run('',0,0);assert.equal(r.status,2);assert.doesNotMatch(r.stdout,/compose /)
  r=run('LTFT_SUPPLIER_CUTOVER_ACTIVE=false\r\n',1,0);assert.equal(r.status,2)
  r=run('LTFT_SUPPLIER_CUTOVER_ACTIVE=true\r\n',0,17);assert.equal(r.status,17);assert.match(r.stdout,/supplier-empty-cutover/);assert.match(r.stdout,/--profile supplier-preparation/)
 }finally{rmSync(root,{recursive:true,force:true})}
})

test('supplier secret initializer preserves existing settings and refuses an existing volume',{skip:process.platform!=='win32'},()=>{
 const root=mkdtempSync(join(tmpdir(),'ltft-secret-policy-'))
 try{
  mkdirSync(join(root,'scripts'));mkdirSync(join(root,'bin'))
  copyFileSync(fileURLToPath(new URL('./init-supplier-local-secret.ps1',import.meta.url)),join(root,'scripts','init-supplier-local-secret.ps1'))
  writeFileSync(join(root,'bin','docker.cmd'),'@echo off\r\nif "%1"=="volume" if "%FAKE_EXISTS%"=="1" echo gls-management-platform_supplier-postgres-data\r\nexit /b 0\r\n')
  const file=join(root,'.env'),run=exists=>spawnSync('pwsh',['-NoProfile','-File',join(root,'scripts','init-supplier-local-secret.ps1')],{encoding:'utf8',env:{...process.env,PATH:join(root,'bin')+delimiter+process.env.PATH,FAKE_EXISTS:String(exists)}})
  writeFileSync(file,'OTHER_SETTING=keep\n');let r=run(1);assert.notEqual(r.status,0);assert.equal(readFileSync(file,'utf8'),'OTHER_SETTING=keep\n')
  r=run(0);assert.equal(r.status,0,r.stderr);const saved=readFileSync(file,'utf8');assert.match(saved,/OTHER_SETTING=keep/);assert.match(saved,/SUPPLIER_POSTGRES_PASSWORD=[a-f0-9]{64}/);assert.doesNotMatch(r.stdout,/[a-f0-9]{64}/)
  r=run(0);assert.equal(r.status,0,r.stderr);assert.equal(readFileSync(file,'utf8'),saved)
 }finally{rmSync(root,{recursive:true,force:true})}
})

test('lightweight launcher refuses to start before supplier cutover is confirmed',{skip:process.platform!=='win32'},()=>{
 const root=mkdtempSync(join(tmpdir(),'ltft-light-policy-'))
 try{
  mkdirSync(join(root,'scripts'))
  copyFileSync(fileURLToPath(new URL('./start-local.ps1',import.meta.url)),join(root,'scripts','start-local.ps1'))
  for(const config of ['', 'LTFT_SUPPLIER_CUTOVER_ACTIVE=false\n']){
   writeFileSync(join(root,'.env'),config)
   const r=spawnSync('pwsh',['-NoProfile','-File',join(root,'scripts','start-local.ps1'),'-LowMemory','-SkipBuild'],{encoding:'utf8',env:{...process.env,LTFT_SUPPLIER_CUTOVER_ACTIVE:''}})
   assert.notEqual(r.status,0)
   assert.match(r.stderr,/corte de fornecedores/i)
  }
 }finally{rmSync(root,{recursive:true,force:true})}
})
