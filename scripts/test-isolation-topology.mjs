// Pure policy for tests that can write to either side of the supplier cutover.
// A caller must explicitly opt in: otherwise its cleanup may target the wrong DB.
export function assertTestTopology({gatewayEnv, pricingEnv, requestedCutover}) {
 const parse=entries=>new Map(entries.map(entry=>{const i=entry.indexOf('=');return [entry.slice(0,i),entry.slice(i+1)]}))
 const gateway=parse(gatewayEnv),pricing=parse(pricingEnv)
 if(requestedCutover!==undefined&&requestedCutover!==''&&requestedCutover!=='1'&&requestedCutover!=='empty')
  throw new Error('LTFT_TEST_SUPPLIER_CUTOVER deve ser 1, empty ou ficar por definir.')
 const splitMentioned=gateway.has('SUPPLIER_SERVICE_URL')||gateway.has('ADDITIONAL_FEES_SERVICE_URL')||
  pricing.has('SUPPLIER_SERVICE_URL')||
  (pricing.has('LTFT_PRICING_OWN_FEES_ENABLED')&&pricing.get('LTFT_PRICING_OWN_FEES_ENABLED').toLowerCase()!=='false')
 if(requestedCutover==='empty'){
  if(gateway.get('SUPPLIER_SERVICE_URL')!=='http://supplier-service:8088'||gateway.has('ADDITIONAL_FEES_SERVICE_URL')||pricing.has('SUPPLIER_SERVICE_URL')||(pricing.has('LTFT_PRICING_OWN_FEES_ENABLED')&&pricing.get('LTFT_PRICING_OWN_FEES_ENABLED').toLowerCase()!=='false'))
   throw new Error('Configuração isolada de fornecedores vazios inválida.')
  return
 }
 if(requestedCutover!=='1'){
  if(splitMentioned)throw new Error('Topologia de fornecedores personalizada: definir LTFT_TEST_SUPPLIER_CUTOVER=1 e verificar o corte isolado.')
  return
 }
 for(const [environment,key,value] of [
  [gateway,'SUPPLIER_SERVICE_URL','http://supplier-service:8088'],
  [gateway,'ADDITIONAL_FEES_SERVICE_URL','http://pricing-service:8086'],
  [pricing,'SUPPLIER_SERVICE_URL','http://supplier-service:8088'],
  [pricing,'LTFT_PRICING_OWN_FEES_ENABLED','true']
 ])if(environment.get(key)!==value)throw new Error(`Configuração isolada de corte inválida: ${key}.`)
}
