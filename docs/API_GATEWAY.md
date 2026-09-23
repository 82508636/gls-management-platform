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

## Repetir o teste local da plataforma

Na raiz do repositório, com os serviços e frontend ligados:

```powershell
node scripts/test-local-platform.mjs --gateway-only
node scripts/test-local-platform.mjs
```

Para diagnosticar a matriz do browser independentemente de uma falha nos testes
API/carga, usar `node scripts/test-local-platform.mjs --browser-only`. Este modo
assinala explicitamente que a suite Gateway não foi executada; não fecha o E2E
completo e não deve substituir o comando sem opções na validação final.

O primeiro comando verifica API/autenticação/correlação; o segundo acrescenta
a matriz de seis perfis e o ciclo JML no browser. Reutilizam a suite existente,
criam utilizadores temporários e verificam a sua remoção. Os registos de auditoria
JML ficam persistidos; não são alterados clientes ou envios existentes.
As credenciais administrativas são lidas da configuração Compose sem serem
impressas. Se tiverem sido alteradas no Keycloak, definir as variáveis de ambiente
KEYCLOAK_ADMIN e KEYCLOAK_ADMIN_PASSWORD num ambiente local seguro.

Para o browser, pode ser usado o Chrome instalado e um Playwright isolado:

```powershell
npm.cmd install --prefix work/e2e-runtime --no-save playwright@1.62.1
```

O helper deteta esse runtime e o Chrome no caminho habitual do Windows; também
aceita PLAYWRIGHT_EXECUTABLE_PATH. Não altera as dependências do frontend.

`docker compose up` ou reiniciar contentores não incorpora automaticamente
alterações Java. Depois de atualizar o código, executar `scripts/start-local.cmd`
sem `-SkipBuild`, ou reconstruir explicitamente as imagens antes de repetir o E2E.
Não apagar volumes para atualizar imagens. Os healthchecks verdes, isoladamente,
não validam pedidos autenticados ou o desempenho das rotas.

### Arranque em máquinas de desenvolvimento com recursos limitados

O `compose.dev.yaml` usa `-XX:TieredStopAtLevel=1` nos oito serviços Java para
privilegiar o arranque e os primeiros pedidos. Esta opção limita a otimização JIT
e pode reduzir o desempenho máximo em cargas prolongadas; não é uma configuração
para benchmarks ou produção. O `compose.test.yaml` mantém a configuração própria.
Os overrides `DEV_JAVA_TOOL_OPTIONS`, `DEV_CUSTOMER_JAVA_TOOL_OPTIONS` e
`DEV_GATEWAY_JAVA_TOOL_OPTIONS` substituem integralmente os valores por defeito.
O teto de CPU do Gateway e Identity é 1 CPU, configurável através de
`DEV_GATEWAY_CPUS` e `DEV_IDENTITY_CPUS`; os restantes serviços mantêm 0,5 CPU.
É um teto de utilização, não uma reserva permanente. Na validação local de 21/09,
repor 0,5 CPU nestes dois componentes voltou a produzir timeouts JML mesmo após
inicialização. Não foram aumentados os limites de memória nem os timeouts JML.
Os atrasos dos primeiros pedidos aos serviços de negócio continuam a exigir
validação própria; este ajuste não comprova a resolução do arranque a frio.

As sondagens PowerShell de arranque usam `127.0.0.1`: nesta máquina, sondagens
com `localhost` expiravam apesar de o mesmo endpoint responder pelo endereço
IPv4. O endereço público OIDC continua a usar `localhost`; não alterar o issuer
para contornar problemas nas sondagens.
