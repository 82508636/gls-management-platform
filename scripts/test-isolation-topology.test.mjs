import test from 'node:test'
import assert from 'node:assert/strict'
import {assertTestTopology} from './test-isolation-topology.mjs'

const gatewayEnv=['SUPPLIER_SERVICE_URL=http://supplier-service:8088','ADDITIONAL_FEES_SERVICE_URL=http://pricing-service:8086']
const pricingEnv=['SUPPLIER_SERVICE_URL=http://supplier-service:8088','LTFT_PRICING_OWN_FEES_ENABLED=true']
test('a topologia antiga não exige opção de corte',()=>assert.doesNotThrow(()=>assertTestTopology({gatewayEnv:[],pricingEnv:[]})))
test('um corte não declarado é recusado antes de qualquer escrita ou limpeza',()=>{
 assert.throws(()=>assertTestTopology({gatewayEnv,pricingEnv}),/definir LTFT_TEST_SUPPLIER_CUTOVER=1/)
 assert.throws(()=>assertTestTopology({gatewayEnv:[],pricingEnv}),/definir LTFT_TEST_SUPPLIER_CUTOVER=1/)
 assert.throws(()=>assertTestTopology({gatewayEnv:[],pricingEnv:['LTFT_PRICING_OWN_FEES_ENABLED=TRUE']}),/definir LTFT_TEST_SUPPLIER_CUTOVER=1/)
 assert.throws(()=>assertTestTopology({gatewayEnv:[],pricingEnv:['LTFT_PRICING_OWN_FEES_ENABLED=1']}),/definir LTFT_TEST_SUPPLIER_CUTOVER=1/)
 assert.doesNotThrow(()=>assertTestTopology({gatewayEnv:[],pricingEnv:['LTFT_PRICING_OWN_FEES_ENABLED=FALSE']}))
})
test('o corte declarado exige a configuração completa e exata',()=>{
 assert.doesNotThrow(()=>assertTestTopology({gatewayEnv,pricingEnv,requestedCutover:'1'}))
 assert.throws(()=>assertTestTopology({gatewayEnv,pricingEnv:[],requestedCutover:'1'}),/inválida/)
 assert.throws(()=>assertTestTopology({gatewayEnv:['SUPPLIER_SERVICE_URL=http://outside'],pricingEnv,requestedCutover:'1'}),/inválida/)
 assert.throws(()=>assertTestTopology({gatewayEnv:[],pricingEnv:[],requestedCutover:'yes'}),/deve ser 1/)
})
test('fornecedores vazios exige rota isolada sem mudar taxas',()=>{
 const supplier=['SUPPLIER_SERVICE_URL=http://supplier-service:8088']
 assert.doesNotThrow(()=>assertTestTopology({gatewayEnv:supplier,pricingEnv:[],requestedCutover:'empty'}))
 assert.throws(()=>assertTestTopology({gatewayEnv:supplier,pricingEnv:[]}),/definir/)
 assert.throws(()=>assertTestTopology({gatewayEnv,pricingEnv:[],requestedCutover:'empty'}),/inválida/)
 assert.throws(()=>assertTestTopology({gatewayEnv:supplier,pricingEnv,requestedCutover:'empty'}),/inválida/)
})
