// Writes only to the disposable Compose topology, after verifying isolation.
import {assertTestIsolation} from './assert-test-isolation.mjs'
import {execFileSync} from 'node:child_process'
import {createHash,randomBytes} from 'node:crypto'
import assert from 'node:assert/strict'
import {fileURLToPath} from 'node:url'

process.env.LTFT_TEST_SUPPLIER_CUTOVER??='1'
assertTestIsolation()
const root=fileURLToPath(new URL('../',import.meta.url))
const config=JSON.parse(execFileSync('docker',['compose','-f','compose.yaml','-f','compose.test.yaml','config','--format','json'],{cwd:root,encoding:'utf8',stdio:['ignore','pipe','pipe']}))
const suffix=randomBytes(8).toString('hex'), username=`cutover-${suffix}`, password=`Test-${randomBytes(24).toString('base64url')}!aA1`
const kc='http://localhost:8180',gateway='http://localhost:8090',redirect='http://localhost:5173/'
const form={'Content-Type':'application/x-www-form-urlencoded'}
const master=config.services.keycloak.environment
const getMaster=async()=>{const r=await fetch(`${kc}/realms/master/protocol/openid-connect/token`,{method:'POST',headers:form,body:new URLSearchParams({client_id:'admin-cli',grant_type:'password',username:master.KC_BOOTSTRAP_ADMIN_USERNAME,password:master.KC_BOOTSTRAP_ADMIN_PASSWORD})});assert.equal(r.status,200,'Autenticação de administração');return (await r.json()).access_token}
let userId
async function admin(path,init={}){const token=await getMaster();const r=await fetch(`${kc}/admin/realms/ltft${path}`,{...init,headers:{Authorization:`Bearer ${token}`,'Content-Type':'application/json'}});assert(r.ok,`Keycloak ${path}: ${r.status}`);return r}
try{
 const created=await admin('/users',{method:'POST',body:JSON.stringify({username,enabled:true,emailVerified:true,firstName:'Cutover',lastName:'Test',email:`${username}@example.test`,credentials:[{type:'password',value:password,temporary:false}]})})
 userId=created.headers.get('location').split('/').pop()
 const role=await (await admin('/roles/ADMIN')).json()
 await admin(`/users/${userId}/role-mappings/realm`,{method:'POST',body:JSON.stringify([role])})
 const verifier=randomBytes(48).toString('base64url'),state=randomBytes(24).toString('base64url'),challenge=createHash('sha256').update(verifier).digest('base64url')
 const cookies=new Map()
 async function sessionFetch(url,options={}){const headers=new Headers(options.headers);if(cookies.size)headers.set('Cookie',[...cookies].map(([k,v])=>`${k}=${v}`).join('; '));const r=await fetch(url,{...options,headers,redirect:'manual'});for(const value of r.headers.getSetCookie()){const [name,...rest]=value.split(';',1)[0].split('=');cookies.set(name,rest.join('='))}return r}
 const auth=new URL(`${kc}/realms/ltft/protocol/openid-connect/auth`)
 auth.search=new URLSearchParams({client_id:'ltft-web',redirect_uri:redirect,response_type:'code',scope:'openid profile email',state,code_challenge:challenge,code_challenge_method:'S256'})
 const login=await sessionFetch(auth);assert.equal(login.status,200,'Página de autenticação')
 const html=await login.text(),action=html.match(/<form[^>]+(?:id="kc-form-login"[^>]+action|action)="([^"]+)"/i)?.[1]
 assert(action,'Formulário OIDC')
 let response=await sessionFetch(action.replaceAll('&amp;','&').replaceAll('&#x3D;','=').replaceAll('&#61;','='),{method:'POST',headers:form,body:new URLSearchParams({username,password,credentialId:''})})
 let code
 for(let i=0;i<10;i++){const location=response.headers.get('location');assert(location,'Redirecionamento OIDC');const dest=new URL(location,kc);if(dest.origin===new URL(redirect).origin){assert.equal(dest.searchParams.get('state'),state);code=dest.searchParams.get('code');break}response=await sessionFetch(dest)}
 assert(code,'Código OIDC')
 const tokenResponse=await fetch(`${kc}/realms/ltft/protocol/openid-connect/token`,{method:'POST',headers:form,body:new URLSearchParams({grant_type:'authorization_code',client_id:'ltft-web',code,code_verifier:verifier,redirect_uri:redirect})})
 assert.equal(tokenResponse.status,200,'Troca do token');const token=(await tokenResponse.json()).access_token
 async function api(path,expected,options={}){
  const headers={Authorization:`Bearer ${token}`,'Content-Type':'application/json',...options.headers}
  let r=await fetch(gateway+path,{...options,headers,signal:AbortSignal.timeout(100000)})
  if(r.status===504&&options.headers?.['Idempotency-Key']){
   // A timeout does not mean failure: ask only for the existing operation's
   // status and never redispatch a potentially committed write.
   const deadline=Date.now()+120000
   do{
    await new Promise(resolve=>setTimeout(resolve,2000))
    r=await fetch(gateway+path,{...options,headers:{...headers,'Idempotency-Status':'true'},signal:AbortSignal.timeout(100000)})
   }while((r.status===202||r.status===504)&&Date.now()<deadline)
   if(r.status===expected)console.log(`PASS: resultado de ${path} recuperado após timeout, sem reenviar a operação.`)
  }
  assert.equal(r.status,expected,`${options.method??'GET'} ${path}`);return r.json()
 }
 if(process.env.LTFT_TEST_SUPPLIER_CUTOVER==='empty'){
  const claims=JSON.parse(Buffer.from(token.split('.')[1],'base64url').toString('utf8'))
  assert.equal(typeof claims.iss,'string');assert.equal(typeof claims.sub,'string')
  const owner=createHash('sha256').update(`${claims.iss}\n${claims.sub}`).digest('hex')
  const key=`legacy-${suffix}`
  const sql=query=>execFileSync('docker',['exec','gls-management-platform-test-catalog-postgres-1','psql','-U','catalog','-d','catalog','-v','ON_ERROR_STOP=1','-Atc',query],{encoding:'utf8',stdio:['ignore','pipe','pipe']}).trim()
  sql(`insert into request_operations(owner_id,operation_key,fingerprint,permissions,state,created_at) values ('${owner}','${key}','fixture','fixture','EXPIRED','2020-01-01')`)
  try{
   const request={method:'POST',headers:{'Idempotency-Key':key},body:JSON.stringify({designation:`OLD ${suffix}`,active:true,color:'#123456'})}
   await api('/api/supplier-service/suppliers/categories',409,request)
   await api('/api/supplier-service/suppliers/categories',409,{...request,headers:{...request.headers,'Idempotency-Status':'true'}})
   const count=execFileSync('docker',['exec','gls-management-platform-test-supplier-postgres-1','psql','-U','supplier','-d','supplier','-Atc',`select count(*) from request_operations where owner_id='${owner}' and operation_key='${key}'`],{encoding:'utf8'}).trim()
   assert.equal(count,'0','Uma reserva antiga não deve ser copiada nem executada.')
   console.log('PASS: reserva antiga bloqueada sem copiar dados ou repetir a operação.')
  }finally{sql(`delete from request_operations where owner_id='${owner}' and operation_key='${key}' and fingerprint='fixture'`)}
 }
 if(process.env.LTFT_TEST_MIGRATED_DATA==='1'){
  const base='/api/supplier-service/suppliers/22222222-2222-4222-8222-222222222222'
  const supplier=await api(base,200);assert.equal(supplier.data.shortName,'Fornecedor teste')
  const before=await api(`${base}/ledger`,200)
  assert.equal(Number(before.total),25);assert.equal(Number(before.paid),10);assert.equal(Number(before.outstanding),15)
  const documents=await api(`${base}/documents`,200);assert(documents.some(d=>d.id==='99999999-9999-4999-8999-999999999999'))
  const payment={method:'POST',headers:{'Idempotency-Key':`payment-${suffix}`},body:JSON.stringify({receiptNumber:`TEST-${suffix}`,paymentDate:'2026-11-02',method:'TRANSFER',allocations:[{invoiceId:'77777777-7777-4777-8777-777777777777',amount:5}]})}
  const first=await api(`${base}/ledger/payments`,201,payment),again=await api(`${base}/ledger/payments`,201,payment)
  assert.equal(first.id,again.id,'Pagamento repetido deve devolver a mesma operação')
  const after=await api(`${base}/ledger`,200);assert.equal(Number(after.paid),15);assert.equal(Number(after.outstanding),10)
  console.log('PASS: fornecedor e documento migrados consultados; liquidação parcial idempotente e saldo corretos.')
 }
 const categoryRequest={method:'POST',headers:{'Idempotency-Key':`category-${suffix}`},body:JSON.stringify({designation:`TESTE ${suffix}`,active:true,color:'#123456'})}
 const cat=await api('/api/supplier-service/suppliers/categories',201,categoryRequest)
 const catRepeated=await api('/api/supplier-service/suppliers/categories',201,categoryRequest)
 assert.equal(catRepeated.id,cat.id,'Categoria repetida deve devolver a mesma operação')
 const list=await api('/api/suppliers/categories',200);assert(list.some(x=>x.id===cat.id),'Categoria disponível no caminho antigo')
 if(process.env.LTFT_TEST_SUPPLIER_CUTOVER==='empty'){
  if(process.env.LTFT_TEST_REMOTE_CARRIER==='1'){
   const supplierRequest={method:'POST',headers:{'Idempotency-Key':`carrier-${suffix}`},body:JSON.stringify({shortName:`Carrier ${suffix}`,categoryId:cat.id,carrier:true,freightForwarder:false,active:true,company:'Empresa teste',billingAddress:{country:'PT'},billingAgency:'LTFT',vatRegime:'NORMAL',shippingAddress:{country:'PT'},payment:'IMMEDIATE',authorizedAgencies:['LTFT'],language:'pt-PT'})}
   const carrier=await api('/api/supplier-service/suppliers',201,supplierRequest)
   const query=(service,query)=>execFileSync('docker',['exec',`gls-management-platform-test-${service}-postgres-1`,'psql','-U',service,'-d',service,'-v','ON_ERROR_STOP=1','-Atc',query],{encoding:'utf8',stdio:['ignore','pipe','pipe']}).trim()
   assert.equal(query('supplier',`select count(*) from suppliers where id='${carrier.id}'`),'1')
   assert.equal(query('catalog',`select count(*) from suppliers where id='${carrier.id}'`),'0')
   const fee={method:'POST',headers:{'Idempotency-Key':`remote-fee-${suffix}`},body:JSON.stringify({code:`R_${suffix}`,internalName:'Taxa fornecedor novo',customerName:'Taxa fornecedor novo',feeType:'OTHER',vat:'AUTO',active:true,displayOrder:0,priceRules:[{supplierId:carrier.id,price:2,priceUnit:'EUR',calculation:'SHIPMENT',every:1,discountUnit:'EUR',vat:'AUTO'}],conditionMatch:'ALL',conditions:[],quickMenus:['SHIPMENTS','COLLECTIONS','CUSTOMER_AREA'].map(context=>({context,enabled:false,inputType:'CHECKBOX'})),customerSpecificPrice:false})}
   await api('/api/additional-fees',201,fee)
   console.log('PASS: catálogo valida taxa de transportadora criada apenas no novo serviço.')
   execFileSync('docker',['stop','gls-management-platform-test-supplier-service-1'],{stdio:'ignore'})
   try {
    const unavailable={...fee,headers:{'Idempotency-Key':`remote-offline-${suffix}`}}
    await api('/api/additional-fees',503,unavailable)
    console.log('PASS: falha da transportadora bloqueia a validação de taxas sem usar dados antigos.')
   } finally {execFileSync('docker',['compose','up','-d','--wait','supplier-service'],{cwd:root,stdio:'ignore',timeout:240000})}
  }
  execFileSync('docker',['stop','gls-management-platform-test-catalog-service-1'],{stdio:'ignore'})
  try{
   const unavailable={method:'POST',headers:{'Idempotency-Key':`offline-${suffix}`},body:JSON.stringify({designation:`OFFLINE ${suffix}`,active:true,color:'#123456'})}
   await api('/api/supplier-service/suppliers/categories',503,unavailable)
   console.log('PASS: indisponibilidade do catálogo bloqueia a gravação no novo serviço.')
  }finally{execFileSync('docker',['start','gls-management-platform-test-catalog-service-1'],{stdio:'ignore'})}
  console.log('PASS: criação e repetição idempotente de categoria na base de fornecedores.')
  process.exitCode=0
 } else {
 const feeRequest={method:'POST',headers:{'Idempotency-Key':`fee-${suffix}`},body:JSON.stringify({code:`T_${suffix}`,internalName:'Taxa isolada',customerName:'Taxa isolada',feeType:'OTHER',vat:'AUTO',active:true,displayOrder:0,priceRules:[{price:2,priceUnit:'EUR',calculation:'SHIPMENT',every:1,discountUnit:'EUR',vat:'AUTO'}],conditionMatch:'ALL',conditions:[],quickMenus:['SHIPMENTS','COLLECTIONS','CUSTOMER_AREA'].map(context=>({context,enabled:false,inputType:'CHECKBOX'})),customerSpecificPrice:false})}
 const fee=await api('/api/additional-fees',201,feeRequest)
 const feeRepeated=await api('/api/additional-fees',201,feeRequest)
 assert.equal(feeRepeated.id,fee.id,'Taxa repetida deve devolver a mesma operação')
 for(const path of ['/api/catalog-service/additional-fees','/api/pricing-service/pricing/additional-fees']){const fees=await api(path,200);assert(fees.some(x=>x.id===fee.id),`Taxa disponível em ${path}`)}
 const sql=(service,user,db,query)=>execFileSync('docker',['exec',`gls-management-platform-test-${service}-1`,'psql','-U',user,'-d',db,'-Atc',query],{encoding:'utf8',stdio:['ignore','pipe','pipe']}).trim()
 assert.equal(sql('supplier-postgres','supplier','supplier',`select count(*) from supplier_categories where id='${cat.id}'`),'1','Categoria na base de fornecedores')
 assert.equal(sql('catalog-postgres','catalog','catalog',`select count(*) from supplier_categories where id='${cat.id}'`),'0','Categoria não escrita no catálogo')
 assert.equal(sql('pricing-postgres','pricing','pricing',`select count(*) from additional_fees where id='${fee.id}'`),'1','Taxa na base de preços')
 assert.equal(sql('catalog-postgres','catalog','catalog',`select count(*) from additional_fees where id='${fee.id}'`),'0','Taxa não escrita no catálogo')
 console.log('PASS: autenticação, criação e repetição idempotente de categoria e taxa, compatibilidade das rotas e isolamento das escritas.')
 }
}finally{if(userId)await admin(`/users/${userId}`,{method:'DELETE'})}
