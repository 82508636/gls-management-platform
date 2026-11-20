# Estado consolidado da implementação

Atualizado em 9 de setembro de 2026.

## Operacional

- Parent Maven único para todos os módulos ativos, com Java 21, Spring Boot 3.5.15, Spring Cloud 2025.0.3 e versões
  internas centralizadas; os POMs filhos deixaram de repetir versões de plataforma.
- Compose separado entre topologia comum, desenvolvimento persistente e testes integrados efémeros e isolados.
- Limites configuráveis de CPU e memória aplicados a todos os contentores de desenvolvimento e teste; heap Java,
  memória direta, metaspace, Redis e parâmetros leves de PostgreSQL estão ajustados para execução local.
- Segredos obrigatórios retirados dos POMs, configurações Spring, Compose e realm Keycloak; desenvolvimento gera-os
  num `.env` não versionado e a CI gera credenciais efémeras. Apenas Gateway e Keycloak são publicados no loopback;
  microserviços, PostgreSQL e Redis permanecem exclusivamente na rede Compose.
- Contextos Docker dos serviços filtrados para não enviar dependências frontend, artefactos Maven, logs ou temporários
  de execução durante cada build.
- OIDC Authorization Code com PKCE, login, logout, renovação de token e revogação JML imediata.
- `identity-service`, `customer-service`, `pickup-service`, `workforce-service`, `catalog-service`, `pricing-service` e
  `shipment-service`
  isolados por processo e base PostgreSQL.
- Clientes, pesquisa, estados, código por agência, NIF único normalizado e criação sincronizada de Destinatários.
- Validação VIES de empresas e preenchimento auxiliar dos dados fiscais devolvidos.
- CRUD e validação de horários de Pontos Pickup.
- Perfis/categorias auditáveis e fichas de colaboradores persistidas no Workforce.
- Serviços operacionais, grupos e zonas de faturação no Catálogo.
- Tabelas, rotas independentes, escalões e simulação no serviço de Preços.
- Envios persistidos na base própria `shipment`, com snapshots obtidos por contratos autenticados de Clientes e Preços.

## Parcial ou deliberadamente adiado

- A associação de Pontos Pickup a entregas e levantamentos ainda não está integrada no workflow de Envios.
- Colaboradores: criação/consulta persistidas; edição da ficha e fotografia ainda pendentes.
- Fornecedores permanecem em *stand by*.
- Não existe integração real com a API GLS; o fornecedor logístico continua isolado por uma interface mock.
- O API Gateway está operacional e o frontend já aponta para ele. O backend/base legados foram retirados do arranque,
  do reactor Maven e da CI; falta repetir a validação integrada com o novo `shipment-service`.
- O API Gateway normaliza os seus erros e os erros funcionais devolvidos pelos serviços num contrato único com
  `timestamp`, `status`, `message` e `traceId`.

## Estado P0, P1 e P2

### P0

- **Concluído — P0.1 Segurança e permissões:** helper JWT, conversor de roles, autorização de `HEAD` e matriz backend cobertos pelo reactor Maven verde.
- **Concluído — P0.2 JML/Keycloak:** Joiner, Mover, Leaver, auditoria, revogação imediata, compensação de criação
  parcial, timeouts e persistência *fail closed* da decisão local estão implementados e validados. Mover e Leaver
  bloqueiam primeiro o token antigo numa transação independente e só depois alteram o Keycloak.
- **Concluído — P0.3 Estado inicial do cliente:** qualquer criação resulta num cliente inativo; só `ADMIN` altera o estado pelo endpoint dedicado.
- **Concluído — P0.4 Paginação:** conteúdo, metadados, pesquisa e filtro usam a página pedida ao backend.
- **Concluído — P0.5 Sessão OIDC:** recuperação silenciosa, deep-link, refresh partilhado e logout estão implementados sem persistir tokens em `localStorage`.

### P1

- **Concluído — P1.1 API Gateway**, dividido nas seguintes tarefas:
  - **P1.1.1 — Concluído:** módulo Spring Cloud Gateway 4.3.5, porta `8090`, health check e oito rotas explícitas para
    os sete serviços, com arranque Docker integrado confirmado para o corte anterior e nova validação pendente para Envios.
  - **P1.1.2 — Concluído:** autenticação JWT e validação JML *fail closed* no gateway, mantendo validação JML e
    roles nos microserviços.
  - **P1.1.3 — Concluído:** CORS central, cabeçalhos seguros, limites de 2 MB/16 KB e timeouts configuráveis.
  - **P1.1.4 — Concluído:** `X-Correlation-ID` validado, gerado e propagado em pedidos e respostas.
  - **P1.1.5 — Concluído:** frontend migrado para o endpoint único `VITE_GATEWAY_API_URL`; build TypeScript verde.
  - **P1.1.6 — Concluído:** respostas `4xx/5xx`, falhas de ligação, timeouts e erros funcionais dos serviços seguem
    JSON comum com `traceId`, sem expor o corpo interno do serviço.
  - **P1.1.7 — Concluído:** rate limiting por identidade autenticada, com token bucket partilhado em Redis, limites
    configuráveis e cenário E2E de saturação.
  - **P1.1.8 — Concluído:** cache curta e limitada a catálogos de referência, executada depois da validação JML,
    com invalidação em qualquer escrita e telemetria `HIT`/`MISS`.
  - **P1.1.9 — Concluído:** E2E pela porta `8090` cobre Authorization Code + PKCE, `401`, `403`, dez rotas,
    correlação, `HEAD`, payload/cabeçalhos excessivos, cache e saturação do rate limit; a CI arranca toda a topologia e executa-o.
    Falhas e circuit breakers têm testes de componente sem desligar serviços durante o E2E.
- **Concluído — P1.2 Modal JML:** Cancelar, fechar e clicar no overlay limpam todos os dados, incluindo a password;
  os três caminhos foram adicionados ao cenário Playwright.
- **Concluído — P1.3 Operações em curso:** `submitting` e `pendingActionId` impedem duplicação de Joiner/Mover/Leaver
  e de POST/PUT/PATCH/DELETE de clientes.
- **Concluído — P1.4 Conta e pesquisa:** pesquisa/filtros são globais no backend e deep-links carregam diretamente
  `GET /api/customers/{id}`, independententes da página atualmente carregada.
- **Concluído — P1.5 Países:** moradas e faturação apresentam países ISO internacionais; países fora do VIES
  continuam válidos e a validação fiscal devolve `NOT_APPLICABLE`.

O relatório PDF foi retirado do caminho crítico e movido para o backlog P3.

### P2 — automação

- **Concluído:** testes Java de todo o reactor executam em Maven 3.9.11/Java 21 e estão ligados à CI.
- **Concluído:** cenário Playwright de segurança/JML executado sobre o estado consolidado através do API Gateway.
- **Pendente:** testes de componentes frontend com Vitest/React Testing Library, paginação com mais de 50 clientes,
  integração PostgreSQL/Testcontainers e smoke VIES automatizado opt-in.

Os sete microserviços usam a versão de desenvolvimento `0.0.1-SNAPSHOT`. A numeração de release deve ser definida antes de produzir a primeira versão imutável.

## Validação de 3 de setembro de 2026

- Registo histórico: em 3 de setembro ainda estavam acessíveis seis bases de microserviços e a base do backend legado,
  posteriormente retirada do runtime.
- Histórico Flyway sem migrations falhadas em qualquer base.
- Seis microserviços com `/actuator/health` em estado `UP`.
- Login real no Keycloak concluído e sessão OIDC recuperada pelo frontend.
- Chamadas autenticadas com perfil `ADMIN` a Customer, Pickup, Workforce, Identity, Catalog e Pricing devolveram `200`.
- A página de Clientes e a gestão JML carregaram dados reais depois da autenticação.
- Validação VIES e preenchimento dos dados fiscais confirmados no browser.
- Build Maven reproduzível em Java 21 através de `scripts/mvn-docker.cmd`, sem dependência de Maven instalado no Windows.
- `clean test` do reactor Maven confirmado com `BUILD SUCCESS` nos 11 módulos em 3 de setembro de 2026.

## Validação de 8 de setembro de 2026

- Registo histórico: backend legado, seis microserviços, API Gateway, Keycloak e frontend confirmados em execução
  antes do corte final descrito abaixo.
- Corrigida a seleção do construtor de produção do `KeycloakAdminClient` no backend e no `identity-service`.
- O E2E do gateway passou com OIDC Authorization Code + PKCE, `401` comum com `traceId`, dez endpoints autenticados,
  propagação de `X-Correlation-ID` e autorização de `HEAD`.
- Uma primeira execução encontrou um `504` transitório em Catálogo; a rota passou isoladamente e na repetição integral.
  Este sinal deve orientar métricas e circuit breaker, sem ser considerado uma falha persistente.

## Corte final da base legada

- Criado `shipment-service` com PostgreSQL `shipment`, sem importação de registos antigos.
- Envios consultam Clientes/Destinatários e Preços apenas por contratos HTTP autenticados e guardam snapshots locais.
- Removidos do caminho de execução o backend da porta `8080`, a base `gls_management` e os migradores legados.
- A eliminação física do volume `postgres-data` deve ocorrer apenas depois do build e E2E deste corte.

## Organização antes de versionar

### Infraestrutura / P1.4.1 — métricas dos serviços (10 de setembro de 2026)

Este identificador pertence ao plano de **observabilidade**. O antigo P1.4 «Conta e pesquisa»
acima é histórico e não representa esta história. Esta é a checklist única de conclusão;
[OBSERVABILITY.md](OBSERVABILITY.md) contém os contratos técnicos e comandos.

Estado: **implementado; validação de execução pendente — não concluído**.

- [x] Inventariar os oito serviços ativos e reutilizar o Actuator existente.
- [x] Adicionar uma dependência Prometheus por serviço, com versão gerida pelo parent.
- [x] Configurar métricas nativas HTTP/JVM/GC/Hikari, etiqueta de serviço e buckets limitados.
- [x] Manter os serviços internos e separar a porta de gestão do Gateway.
- [x] Implementar a recusa do scrape na porta pública, mesmo com autenticação.
- [x] Evitar etiquetas de dados pessoais e caminhos individuais do Gateway.
- [x] Adicionar teste de listeners reais, auditoria de configuração e smoke dos oito serviços.
- [x] Ligar o smoke à CI e atualizar o health check do Gateway para /readyz.
- [x] Executar a auditoria estática dos Composes de desenvolvimento e testes sem duplicações.
- [x] Executar os testes Java do Gateway, incluindo PrometheusIsolationTest (BUILD SUCCESS confirmado pelo utilizador após o comando direcionado).
- [ ] Executar com sucesso a suite Java completa do reactor após a correção.
- [ ] Reconstruir os serviços e comprovar os oito scrapes, HTTP/JVM/GC/Hikari e isolamento em execução.

Validação recebida em 11 de setembro de 2026: a execução enviada pelo utilizador passou
os 4 testes de platform-security e 22 dos 23 testes do Gateway. O teste
`PrometheusIsolationTest` falhou com 404 no HEAD interno; os sete serviços seguintes
não chegaram a ser testados nessa execução. O exportador Prometheus estava desativado
por defeito no contexto de teste. Foi acrescentado `@AutoConfigureObservability`,
mantendo o exportador real e todas as asserções de isolamento. Foi também atualizada
a propriedade `metrics.path-tags.enabled` indicada pelo aviso de migração do Gateway.
Após a correção, o utilizador confirmou `BUILD SUCCESS` em resposta ao comando
`scripts\mvn-docker.cmd -pl services/api-gateway test`. Este resultado confirma a suite
do Gateway, não a suite completa do reactor nem os oito scrapes em execução.

Bloqueio local: Maven sem acesso à rede para resolver o parent 3.5.15 e dependências;
acesso ao Docker Engine negado nesta sessão na nova verificação. Não foram atribuídos
resultados de testes não executados.
Loki e as histórias posteriores ao Grafana continuam fora deste passo.

### Infraestrutura / P1.4.2 — recolha com Prometheus (11 de setembro de 2026)

Estado: **concluído — recolha automática verificada e teste manual de falha/recuperação confirmado pelo utilizador**.

- [x] Coletor opcional `observability`, imagem oficial fixada, oito destinos pelos nomes DNS Compose.
- [x] Intervalo, timeout e retenção por tempo/tamanho configuráveis, validados antes do arranque.
- [x] Limites de CPU/memória, queries, scrapes e rotação de logs.
- [x] Retenção de armazenamento configurada, com margem WAL/head documentada; não é quota física rígida.
- [x] Histórico persistente em desenvolvimento e tmpfs limitado/isolado em testes.
- [x] Targets estáveis mantêm `up=0` quando indisponíveis; nenhuma aplicação depende do coletor.
- [x] UI/API só em loopback 9091, sem publicar portas internas nem montar Docker socket.
- [x] Auditoria estática aprovada em desenvolvimento e testes; auditoria P1.4.1 continua aprovada.
- [x] Preparar validação promtool, recolha real, histórico, indisponibilidade e recuperação na CI.
- [x] Executar promtool e testes de configuração na imagem fixada (log enviado pelo utilizador: defaults, overrides e rejeição de limites inválidos aprovados).
- [x] Confirmar as oito séries `up=1`, métricas reais e histórico no Prometheus em execução (validação direta por API nesta sessão).
- [x] Validar Pickup `up=0`/recuperação e aplicação disponível sem Prometheus (confirmação do utilizador após o roteiro manual; não é evidência de execução do `--failure-drill` automatizado).

Evidência adicional: `node scripts/validate-prometheus.mjs --runtime` passou nesta sessão:
oito serviços com `up=1`, um destino por serviço, métricas JVM e pelo menos duas amostras
históricas por serviço. O log posteriormente enviado pelo utilizador confirma também
`--config-check` aprovado, contentor Prometheus healthy e `--runtime` aprovado.
Esse log não inclui `--failure-drill`. Posteriormente foi fornecido um roteiro manual
de paragem/recuperação do Pickup e do coletor, confirmado pelo utilizador com «Está a bombar»
ao autorizar P1.4.3. A aceitação deste comportamento baseia-se nessa confirmação manual;
a execução automatizada continua preparada na CI, sem resultado atribuído nesta sessão.

Bloqueio: Docker Engine recusa acesso nesta sessão. Não foram alterados nem interrompidos
serviços/volumes de negócio, e não foi marcado sucesso de testes não executados.
Comandos e consultas para visualização em [OBSERVABILITY.md](OBSERVABILITY.md).

### Infraestrutura / P1.4.3 — Grafana provisionado (11 de setembro de 2026)

Estado: **funcional e validado em execução; teste de persistência de dashboard pessoal pendente — não concluído**.

- [x] Imagem oficial fixada, fonte Prometheus provisionada com UID estável e acesso interno por proxy.
- [x] Dashboard inicial versionável/reproduzível: disponibilidade, JVM, tráfego, latência, erros HTTP, Hikari e GC.
- [x] Segredos aleatórios em ficheiros locais ignorados pelo Git e pelo contexto Docker, montados como secrets.
- [x] Inicializador idempotente, sem alterar .env/Keycloak nem rodar credenciais existentes silenciosamente.
- [x] Interface apenas em 127.0.0.1:3000, login obrigatório, sem registo público.
- [x] Volume persistente para SQLite/configuração/utilizadores; volume e segredos separados nos testes.
- [x] Limites de CPU/memória/logs; nenhum serviço de negócio depende do Grafana.
- [x] Testes do inicializador e auditoria estática aprovados nos Composes de desenvolvimento/testes.
- [x] Validar as oito expressões PromQL do dashboard no Prometheus em execução.
- [x] Preparar validação autenticada da fonte/dashboard e teste de persistência por recriação na CI.
- [x] Confirmar login, dashboard e consulta aos oito serviços através do Grafana em execução (resultado PASS enviado pelo utilizador após voltar a iniciar o Grafana).
- [ ] Confirmar persistência de dashboard criado na UI/API e ausência de duplicações após recriação.

Não há commit/push nesta fase. Aprovação estática não substitui login, provisioning real e persistência.
Os dois segredos de desenvolvimento foram gerados nesta sessão sem apresentar os valores;
estão excluídos do Git e de builds Docker. A tentativa de iniciar `prometheus grafana`
foi bloqueada por acesso negado ao Docker Engine nessa tentativa inicial.
Posteriormente, o utilizador enviou PASS da configuração, autenticação, fonte/dashboard
provisionados e consulta dos oito serviços pelo Grafana, após nova inicialização.
A paragem anterior apresentou OOMKilled=false e ExitCode=137, com sinal de terminação
nos logs; não foi confirmada falta de memória nem identificada a origem da paragem.
O reaparecimento do dashboard provisionado não prova a persistência de um dashboard
pessoal: esse teste mantém-se pendente.

### Infraestrutura / P1.4.4 — painel geral (11 de setembro de 2026)

Estado: **concluído — validação numérica controlada aprovada pelo utilizador**.

- [x] Atualizar o dashboard existente, preservando UID, fonte de dados e IDs dos painéis anteriores.
- [x] Disponibilidade, volume no período, pedidos/segundo e percentagens 5xx/4xx por serviço.
- [x] Latência média, p95/p99 estimados e cauda acima de 5s; limitações dos buckets documentadas.
- [x] Heap, Metaspace, utilização das pools, ligações ativas e pedidos à espera de ligação.
- [x] Filtros por serviço/período e distinção entre ausência de dados, zero e denominador inexistente.
- [x] Manter métricas JVM distintas de métricas Docker; sem novos binders ou séries duplicadas.
- [x] Seis testes de estrutura aprovados e 15 expressões validadas no Prometheus real.
- [x] Confirmar dashboard atualizado por API autenticada e apresentação no browser.
- [x] Preparar testes numéricos com promtool e integrá-los na CI.
- [x] Executar com sucesso os testes numéricos determinísticos: `node scripts/test-dashboard-promql.mjs` (utilizador enviou `SUCCESS` do contentor promtool em 11/09/2026).

O Docker Engine recusou acesso nesta sessão; a execução controlada foi depois realizada
pelo utilizador, que enviou o resultado `SUCCESS`.
Não foram interrompidos serviços nem alterados dados de negócio. O painel atualizado está
em `http://localhost:3000/d/ltft-overview`; a cópia da página inicial manteve a versão antiga
após reload, apesar de o dashboard provisionado estar atualizado. Ver operação e limitações
em [OBSERVABILITY.md](OBSERVABILITY.md). Sem commit/push.

### Infraestrutura / P1.4.5 — correlação entre serviços (11 de setembro de 2026)

Estado: **suite Java direcionada aprovada pelo utilizador; E2E correlacionado pendente — não fechado**.

- [x] Reutilizar `X-Correlation-ID` e `traceId`, sem criar um segundo identificador ou métricas de alta cardinalidade.
- [x] Política única: um valor ASCII seguro até 100 caracteres; UUID novo se ausente, inválido ou duplicado.
- [x] Biblioteca leve `platform-observability`, comum aos oito serviços, sem MVC/Tomcat transitivo no Gateway.
- [x] Filtro servlet anterior à segurança; MDC restaurado em finally e contexto de cada redispatch independente.
- [x] Gateway com estado por pedido/contexto Reactor, sem MDC global em threads reativas.
- [x] Propagação explícita Gateway–JML, serviços–JML, Catálogo–Clientes e Envios–Clientes/Preços.
- [x] Logs de conclusão/chamada interna sem URLs, queries, corpos, cabeçalhos, tokens ou mensagens de exceção.
- [x] Referência nos headers das respostas servlet e no header/JSON dos erros públicos do Gateway.
- [x] Testes preparados para 64 pedidos concorrentes em cada stack, contexto, falhas, referências e sentinelas sensíveis.
- [x] Três testes estáticos de arquitetura aprovados; E2E autenticado integrado na CI existente.
- [x] Executar a suite Java direcionada de `platform-observability`, `platform-security` e Gateway com `-am` (utilizador confirmou `BUILD SUCCESS` antes de autorizar P1.4.6).
- [ ] Reconstruir os serviços e aprovar o E2E Gateway/JML/Clientes com inspeção dos logs.

Docker Engine negado; Maven local sem o parent 3.5.15 e download bloqueado por `Permission denied: getsockopt`.
Uma compilação alternativa com jars antigos também foi bloqueada por acesso ao filesystem; não substitui
a suite oficial e não recebeu resultado PASS. Os serviços em execução não foram reconstruídos/reiniciados.
O utilizador autorizou P1.4.6 após esse `BUILD SUCCESS`; o E2E de P1.4.5 não é dado como concluído.
Comandos em
[OBSERVABILITY.md](OBSERVABILITY.md). Sem commit/push.

### Infraestrutura / P1.4.6 — métricas JML/VIES (14 de setembro de 2026)

Estado: **implementado; validação Java, promtool e produtores em execução pendente — não fechado**.

- [x] Timer JML nos chamadores Gateway/servlet, com duração e resultados fixos allowed/denied/timeout/error/cancelled.
- [x] Medição JML termina antes do encaminhamento; falhas/duração do destino não são contabilizadas como JML.
- [x] VIES: timer por validação lógica e por tentativa efetiva, incluindo retries/espera na duração lógica.
- [x] Separar fiscal invalid de timeout/error; distinguir limite local busy e interrupção, sem tentativas fictícias.
- [x] Respostas JML sem allowed são erro técnico, não revogação; todos os casos continuam fail closed.
- [x] Etiquetas limitadas a outcome e tags comuns; sem NIFs, nomes, moradas, utilizadores, tokens ou traceId.
- [x] Acrescentar cinco painéis ao mesmo dashboard: duração por etapa, falhas técnicas e resultados JML/VIES/tentativas.
- [x] Testes Java determinísticos preparados: relógio controlado, concorrência/cancelamento, timeout, retry, privacidade e permissões do semaphore.
- [x] Verificação de exposição/labels e tráfego real integrada no E2E/CI existente, sem duplicar login ou consulta VIES.
- [x] Quinze testes Node aprovados: dashboard, contrato de métricas e regressão arquitetural de correlação.
- [x] Configuração dos oito serviços aprovada nos Composes dev/test; 24 consultas do dashboard aceites pelo Prometheus real.
- [x] Executar suite Java direcionada incluindo customer-service com as alterações de P1.4.6 (17/09: BUILD SUCCESS, 5m18s).
- [x] Aprovar os 15 cenários promtool atuais (8 anteriores e 7 novos de dependências), 17/09.
- [ ] Reconstruir os serviços e validar `validate-metrics.mjs --runtime --dependency-traffic` após pedido autenticado.
- [ ] Confirmar os novos painéis no Grafana ligado: em 14/09, `--runtime` não obteve readiness e `/api/health` devolveu `ECONNREFUSED` na porta 3000.

Atualização 17/09: Docker acessível e testes Java direcionados aprovados. A emissão
com tráfego autenticado dos serviços reconstruídos continua pendente; a validação
de queries não a substitui. Comandos em [JML_VIES_METRICS.md](JML_VIES_METRICS.md).

### P1.4.7–P1.4.10 — implementação de 17 de setembro de 2026

- [x] P1.4.7: cinco regras configuráveis, tolerância/volume mínimo, painel Grafana
  dedicado, instruções por serviço; oito cenários promtool e falha/recuperação sintética reais aprovados.
- [x] P1.4.8: perfil monitoring (observability é alias), comandos start/stop/sample
  limitados à monitorização, sem dependências dos microserviços; consumo medido.
- [x] P1.4.9: testes de regras, contratos, configuração, filtragem e fixtures runtime;
  CI preparado para autenticação com monitorização ligada/desligada.
- [ ] P1.4.9: executar e aprovar o E2E completo desta revisão. Limite local:
  aproximadamente 550 MiB livres em 8 GiB; não arrancados oito serviços em paralelo.
- [x] P1.4.10: Loki/Alloy opcionais, eventos seguros dos oito serviços, pesquisa por
  serviço/nível/traceId, limites e transporte real até Grafana testado.
- [x] Documentada a perda do histórico Loki temporário ao parar (tmpfs 128 MiB,
  retenção máxima 24h), distinta dos volumes persistentes Grafana/Prometheus.
- [x] Documentada a fronteira de confiança do proxy Docker interno e a necessidade
  de inspect pelo coletor; sem endpoint de escrita ou porta pública.

Não declarar a iniciativa inteira fechada antes do E2E pendente.
Atualização 21/09/2026: imagens reconstruídas e scrapes internos dos oito serviços,
proteção dos endpoints técnicos e contratos JML/VIES com tráfego real aprovados.
Pedidos autenticados simultâneos correlacionados em Gateway/Identity/Customer,
referência nos erros e sentinelas de dados sensíveis aprovados. As dez rotas GET
e VIES (`VALID`) passaram numa execução com serviços inicializados e teto de
1 CPU em Gateway/Identity. Não equivale a aprovação da suite completa: foram
reproduzidos 503 JML com 0,5 CPU e 504 nos primeiros acessos a serviços de negócio.
O E2E revelou também uma cache de referências inoperante (decorator instalado
depois do filtro de escrita Netty); correção e dois testes Java aprovados,
validada na nova imagem em execução em 22/09. O teste da cache passou a
fazer duas leituras consecutivas, sem depender do tempo gasto no VIES.

Atualização 22/09: Grafana autenticado, datasource/dashboard provisionados e
consulta aos oito serviços aprovados. A suite API avançou além da cache, mas a
rajada de 80 pedidos produziu 26 respostas 200 e 54 respostas 500; teste de carga
reprovado, sem aprovação global do P1.4.9. Foram adicionados diagnóstico seguro
por classe de exceção e mapeamento de BulkheadFullException para 503 (não 429:
capacidade esgotada e quota de pedidos são situações distintas). Sete testes
Java direcionados passaram. Na nova imagem, a rajada devolveu 28 respostas 200
e 52 respostas 503; os logs confirmaram `BulkheadFullException`. O mapeamento
incorreto para 500 foi corrigido, mas o E2E de carga continua reprovado: não
houve 429. Falta calibrar/testar separadamente quota Redis e limite de concorrência,
sem desativar proteções nem aceitar 503 como aprovação do teste existente.
O modo browser-only permite diagnosticar a matriz independentemente,
sem ocultar nem aprovar a falha da suite API/carga.
Matriz browser-only aprovada nos seis perfis (ADMIN, OPERATOR, ACCOUNTING,
CUSTOMER, DRIVER, FRONT_DESK), incluindo ciclo JML, refresh/deep-link e logout,
após inicialização. A primeira tentativa após reinício falhou no POST JML por
timeout; a passagem seguinte não elimina esse defeito de arranque a frio.

Comandos, resultados, recursos e limitações:
[OBSERVABILITY_REMAINING.md](OBSERVABILITY_REMAINING.md).

## Blocos de versionamento

### Agência única LTFT (24/09/2026)

- [x] Frontend e contratos ativos unificados em LTFT: clientes, colaboradores,
  fornecedores e restrições de serviços operacionais.
- [x] Contador único de clientes sem prefixo geográfico; códigos antigos preservados.
- [x] Migrations aditivas Customer V2, Workforce V3 e Catalog V5; deduplicação de
  bloqueios sem abrir acessos; fornecedores/moradas/referências não fundidos.
- [x] PostgreSQL isolado: migrações em seis cenários, constraints, esgotamento do
  contador, JSON de fornecedores e seed reexecutável sem eliminação de clientes.
- [x] Build frontend e imagens dos três serviços.
- [x] Reactor Maven: 222 testes, sem falhas/erros/skips; dados locais verificados
  antes/depois das migrations, preservando códigos e restantes campos.
- [x] E2E browser/API LTFT, fornecedores, colaboradores/Keycloak e taxas adicionais
  aprovados em 30/09/2026, após ajuste de CPU de Catalog e Workforce.
- [x] Primeiro login após arranque a frio das JVM validado em duas execuções em
  01/10/2026: clientes/perfis/categorias 200 sem retries do teste. Identity prepara
  JWT/JWKS e leitura JML antes de ficar saudável; Keycloak usa issuer estável.
  23 testes Identity aprovados. Bases/Redis permaneceram ligados; não é teste
  de recuperação integral do Docker nem de carga (ver `docs/LTFT_UNIFICATION.md`).
- [ ] Workforce: primeira criação após reinício ainda pode exceder o deadline
  de 8 s (01/10: backend 201 em 8.1 s, Gateway 504; JML 24 ms). Aumentar CPU
  reduziu a limitação mas não resolveu todos os custos de primeiro uso.
- A futura distinção através dos fornecedores não foi implementada. Procedimento,
  política de migração e verificações em `docs/LTFT_UNIFICATION.md`.

### Colaboradores e criação explícita de contas (23/09/2026)

- [x] Botão Guardar colaborador ligado à persistência Workforce, código automático,
  referências por ID, validações e auditoria.
- [x] Listagem real com pesquisa/filtro/paginação e consulta completa restrita a ADMIN.
- [x] Administração: botão Criar conta no Keycloak, reutilizando Identity/JML, sem
  criar contas automaticamente ao guardar a ficha nem conceder permissões pelo catálogo.
- [x] Build frontend e 13 testes Java selecionados aprovados.
- [x] Migrations Workforce/Identity aplicadas; E2E browser da ficha e criação de conta
  de teste aprovado em 24/09/2026, incluindo associação persistida, duplicado 409,
  definição/confirmar/mostrar password e alteração de perfil na vista lateral.
- [x] 15 testes Identity selecionados aprovados; build frontend aprovado.
- [x] Associação explícita colaborador–Keycloak, vista lateral com revisão de perfil,
  password/confirmar/mostrar e opção de alteração no primeiro login; menu extra removido.
- Limitações: fotografia e edição da ficha ainda não implementadas.
  Detalhes em `docs/COLLABORATORS.md`.

### Fornecedores — dados gerais (23/09/2026)

- [x] Substituir o ecrã Stand by por listagem, pesquisa, criação, edição e desativação.
- [x] Categorias geríveis, código automático, auditoria e concorrência otimista.
- [x] Dados fiscais/contactos/expedição/pagamento, IBAN/SWIFT e agências Fafe/Taipas.
- [x] Reutilizar VIES para preenchimento fiscal sem sobrescrever alterações durante a consulta.
- [x] Persistência no catalog-service, migration V3 aditiva e encaminhamento pelo Gateway.
- [x] ADMIN escreve; ADMIN/ACCOUNTING consultam, incluindo proteção de HEAD.
- [x] Build frontend e 18 testes Java selecionados aprovados (9 de fornecedores + 9 de taxas).
- [x] Migration V3 aplicada e E2E browser/OIDC aprovado: criar categoria/fornecedor,
  recarregar, editar/desativar, auditoria, versão desatualizada 409, agência/IBAN 422
  e layout desktop/mobile. Dados temporários removidos pelo teste.
- Observação: uma execução anterior recebeu 504 do Gateway; a repetição integral
  passou sem alterar timeouts. Isto não encerra o problema transversal de latência.
- Fora deste incremento: conta corrente, filiais, certificados/documentação, integração
  de faturação e migração dos seletores existentes de transportadoras/taxas.
- Contrato e comandos: `docs/SUPPLIERS.md`.
- [x] Catálogo inicial com as 20 categorias distintas da referência, cores editáveis,
  pesquisa/ordenação/paginação e desativação reversível. Migration V4 preserva entradas
  existentes. Build frontend e 10 testes Java de fornecedores aprovados.
- [x] E2E das categorias aprovado: 20 entradas sem duplicados, cor persistida/editável,
  desativação/reativação e regressão de criação/edição de fornecedores. Limpeza dos
  registos temporários concluída; Catálogo saudável.

### Taxas adicionais — configuração comercial (22/09/2026)

- Frontend em `/configuracao/taxas-adicionais`, com listagem e editor de duas abas.
- Backend no Catálogo, migration V2, auditoria, controlo de versão e edição ADMIN.
- Serviços/zonas existentes; GLS Taipas/GLS Fafe; seletores Todos persistidos como wildcards.
- Regras de preços, condições E/OU, menus rápidos e opções de personalização guardadas.
- Build frontend e nove testes Java aprovados; E2E de persistência/browser em validação.
- Não aplica ainda taxas a envios nem calcula faturação; âmbito e API em [ADDITIONAL_FEES.md](ADDITIONAL_FEES.md).

As alterações devem ser revistas e versionadas por blocos coerentes, sem misturar temporários de execução:

1. infraestrutura e bibliotecas comuns;
2. extração dos microserviços e migrations;
3. segurança OIDC/JML e autorização;
4. Clientes, Destinatários e VIES;
5. Pickup e Workforce;
6. Catálogo e zonas de faturação;
7. Preços e integração transitória com Envios;
8. frontend e documentação.

Diretórios de execução como `work/runtime`, dependências explodidas e artefactos `target` não devem entrar nos commits.
