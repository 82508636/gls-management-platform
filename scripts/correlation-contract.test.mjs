import { test } from 'node:test'
import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'
const read = path => readFileSync(new URL('../' + path, import.meta.url), 'utf8')
const services = ['api-gateway', 'identity-service', 'customer-service', 'pickup-service', 'workforce-service', 'catalog-service', 'pricing-service', 'shipment-service']

test('all eight builds install the common correlation library before dependent libraries/services', () => {
  for (const service of services) {
    assert(read(`services/${service}/pom.xml`).includes('<artifactId>platform-observability</artifactId>'))
    const docker = read(`services/${service}/Dockerfile`)
    assert(docker.indexOf('-f libs/platform-observability/pom.xml') < docker.indexOf(`-f services/${service}/pom.xml`))
    if (docker.includes('-f libs/platform-security/pom.xml'))
      assert(docker.indexOf('-f libs/platform-observability/pom.xml') < docker.indexOf('-f libs/platform-security/pom.xml'))
    const config = read(`services/${service}/src/main/resources/application.yml`)
    if (service !== 'api-gateway') assert(config.includes('%X{traceId:-}'))
    assert(!/tags:[\s\S]{0,100}(traceId|correlationId)/.test(config))
  }
})

test('explicit propagation on platform clients, not on external VIES/Keycloak clients', () => {
  for (const path of [
    'libs/platform-security/src/main/java/pt/glsmanagement/security/IdentityAwareJwtDecoderAutoConfiguration.java',
    'services/catalog-service/src/main/java/pt/glsmanagement/platform/customer/RemoteCustomerReferenceLookup.java',
    'services/shipment-service/src/main/java/pt/glsmanagement/platform/shipment/RemoteCustomerService.java',
    'services/shipment-service/src/main/java/pt/glsmanagement/platform/shipment/RemotePricingService.java',
  ]) assert(read(path).includes('InternalCorrelationInterceptor'))
  for (const path of [
    'services/customer-service/src/main/java/pt/glsmanagement/platform/integration/vies/ViesConfiguration.java',
    'services/identity-service/src/main/java/pt/glsmanagement/identity/domain/KeycloakAdminClient.java',
  ]) assert(!read(path).includes('InternalCorrelationInterceptor'))
  assert(read('services/api-gateway/src/main/java/pt/glsmanagement/gateway/IdentityAccessWebFilter.java').includes('headers.set(CorrelationIdFilter.HEADER, id)'))
})

test('Gateway does not gain a servlet starter from observability, and servlet auto-configuration is conditional', () => {
  const pom = read('libs/platform-observability/pom.xml')
  assert(!pom.includes('spring-boot-starter-web'))
  assert(pom.includes('<artifactId>jakarta.servlet-api</artifactId><optional>true</optional>'))
  assert(read('libs/platform-observability/src/main/java/pt/glsmanagement/observability/CorrelationServletAutoConfiguration.java')
    .includes('ConditionalOnWebApplication.Type.SERVLET'))
})
