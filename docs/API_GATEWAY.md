# API Gateway

## Objetivo

O `api-gateway` é a entrada HTTP única usada pelo frontend. Usa Spring Boot 3.5.15 e Spring Cloud Gateway 4.3.5,
corre na porta `8090`, valida o JWT e encaminha apenas a
superfície `/api` explicitamente publicada. Endpoints internos (`/internal/**`) e endpoints de administração técnica
não são expostos.

O gateway valida o JWT e consulta o estado JML no `identity-service` antes de encaminhar **ou servir uma resposta em
cache**. Se a decisão não estiver disponível, o acesso falha de forma fechada. Cada microserviço repete a validação do
JWT, do JML e das roles. Esta defesa em profundidade evita que um acesso direto à porta interna altere as permissões.

## Rotas publicadas

Métricas P1.4.1: o listener de gestão está em `api-gateway:9090`, apenas na rede Docker.
A prontidão pública é `http://localhost:8090/readyz`; o endpoint Prometheus não é exposto
na porta 8090. Ver [OBSERVABILITY.md](OBSERVABILITY.md) para contratos e validação.

O filtro global `DedupeResponseHeader` mantém um único `Access-Control-Allow-Origin` e
`Access-Control-Allow-Credentials`: o Gateway e os serviços servlet aplicam CORS e a duplicação
fazia o browser rejeitar respostas HTTP 200. O E2E da validação fiscal envia `Origin`, verifica
o preflight e exige uma única origem na resposta autenticada. Um teste sem `Origin` não cobre
esta falha. A lista de origens autorizadas continua definida em `CORS_ALLOWED_ORIGINS`.

| Rota | Destino |
|---|---|
| `/api/pickup-points/**` | `pickup-service` |
| `/api/customers/**`, `/api/recipients/**`, `/api/vat-validations/**` | `customer-service` |
| `/api/reference-data/**` | `workforce-service` |
| `/api/admin/users/**` | `identity-service` |
| `/api/operational-services/**`, `/api/service-groups/**`, `/api/billing/zones/**` | `catalog-service` |
| `/api/pricing/**` | `pricing-service` |
| `/api/shipments/**`, `/api/customers/{id}/services` | `shipment-service` |

A rota específica `/api/customers/{id}/services` precede a rota geral de Clientes para encaminhar a conta do cliente
para o `shipment-service`.

## Políticas transversais implementadas

- autenticação JWT obrigatória e sem sessão de servidor em `/api/**`;
- CORS restrito às origens configuradas;
- limite de 2 MB por pedido e 16 KB para cabeçalhos;
- timeout de ligação de 2 segundos e resposta de 10 segundos por defeito;
- timeout HTTP e do circuit breaker de 18 segundos para a rota de Clientes, permitindo que as tentativas limitadas
  ao VIES terminem e devolvam o estado controlado `UNAVAILABLE` em vez de um `503` prematuro;
- cabeçalhos HTTP seguros;
- contrato JSON comum para erros do gateway e respostas de erro dos serviços, sem detalhes internos;
- criação ou validação de `X-Correlation-ID`, propagado ao serviço e devolvido ao cliente;
- configuração no namespace nativo `spring.cloud.gateway.server.webflux`, sem depender do migrador de propriedades;
- circuit breaker independente para cada destino;
- cache curta e limitada apenas para catálogos de referência, sempre depois da validação JML;
- rate limiting distribuído em Redis, por identidade autenticada: 20 pedidos/segundo e rajada de 40 por defeito;
- métricas e health check por Actuator.

## Cache e rate limiting

A cache aceita exclusivamente leituras `GET` de perfis/categorias profissionais, grupos de serviços e zonas de
faturação. Tem TTL de 30 segundos e limite de 256 entradas por instância. Uma escrita em qualquer desses catálogos
invalida todas as entradas de referência. O cabeçalho `X-Platform-Cache` indica `HIT` ou `MISS`. Dados de clientes,
utilizadores, envios, preços e decisões de autorização nunca são guardados nesta cache. Como a decisão JML é validada
antes dos filtros de routing, até um `HIT` exige uma sessão atualmente autorizada.

O rate limiting usa um token bucket em Redis e a identidade autenticada como chave. Assim, várias instâncias do gateway
partilham a mesma decisão e um utilizador não obtém mais capacidade por mudar de instância. Pedidos API sem identidade
não criam um bucket anónimo partilhado e já são recusados pela camada de autenticação. Os cabeçalhos `X-RateLimit-*`
são expostos por CORS para diagnóstico pelo cliente web.

## Configuração local

- `VITE_GATEWAY_API_URL=http://localhost:8090/api`
- `API_GATEWAY_PORT=8090`
- `GATEWAY_CONNECT_TIMEOUT_MS=2000`
- `GATEWAY_RESPONSE_TIMEOUT=10s`
- `GATEWAY_CIRCUIT_BREAKER_TIMEOUT=8s`
- `GATEWAY_CUSTOMER_CIRCUIT_BREAKER_TIMEOUT=18s`
- `GATEWAY_MAX_REQUEST_SIZE=2MB`
- `GATEWAY_MAX_HEADER_SIZE=16KB`
- `GATEWAY_RATE_LIMIT_REPLENISH=20`
- `GATEWAY_RATE_LIMIT_BURST=40`
- `GATEWAY_IDENTITY_TIMEOUT=5s` — margem para arranque e ambientes de desenvolvimento com CPU limitada; a decisão JML continua síncrona e *fail closed*.
- `GATEWAY_REFERENCE_CACHE_TTL=30s`
- `GATEWAY_REFERENCE_CACHE_MAX_ENTRIES=256`
- `REDIS_TIMEOUT=2s`
- `SHIPMENT_SERVICE_URL=http://shipment-service:8087` dentro do Compose

Todos os destinos usam os nomes dos serviços da rede Compose; não existe fallback para o backend legado.

No Compose local, apenas o gateway e o Keycloak publicam portas no loopback. As portas dos microserviços, bases de
dados e Redis permanecem exclusivas da rede interna e os respetivos logs são consultados através do Compose.
