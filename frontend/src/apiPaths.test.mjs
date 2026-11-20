import {test} from 'node:test'
import assert from 'node:assert/strict'
import {serviceApiUrl} from './apiPaths.ts'

const base='http://localhost:8090/api', origin='http://localhost:5173'
test('mapeia cada domínio para o serviço responsável',()=>{
  for(const [legacy,expected] of [
    ['/customers','/customer-service/customers'],
    ['/customers/123/services','/shipment-service/customers/123/services'],
    ['/customers/123/monthly-agreements','/customer-service/customers/123/monthly-agreements'],
    ['/recipients','/customer-service/recipients'],['/vat-validations','/customer-service/vat-validations'],
    ['/shipments','/shipment-service/shipments'],['/pickup-points','/pickup-service/pickup-points'],
    ['/collaborators','/workforce-service/collaborators'],['/reference-data/drivers','/workforce-service/reference-data/drivers'],
    ['/admin/users','/identity-service/admin/users'],['/operational-services','/catalog-service/operational-services'],
    ['/service-groups','/catalog-service/service-groups'],['/billing/zones','/catalog-service/billing/zones'],
    ['/additional-fees','/catalog-service/additional-fees'],['/suppliers','/supplier-service/suppliers'],
    ['/pricing/plans','/pricing-service/pricing/plans'],
  ]) assert.equal(serviceApiUrl(base+legacy,base,origin),base+expected)
})
test('preserva parâmetros e não altera endereços externos ou já normalizados',()=>{
 assert.equal(serviceApiUrl(base+'/shipments?page=2&query=a',base,origin),base+'/shipment-service/shipments?page=2&query=a')
 assert.equal(serviceApiUrl('https://example.test/api/customers',base,origin),'https://example.test/api/customers')
 assert.equal(serviceApiUrl(base+'/customer-service/customers',base,origin),base+'/customer-service/customers')
 assert.equal(serviceApiUrl(base+'/customers-extra',base,origin),base+'/customers-extra')
})
