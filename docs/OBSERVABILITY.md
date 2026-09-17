# Observabilidade — P1.4.1 a P1.4.10

Âmbito: métricas nativas dos oito serviços ativos, recolha opcional com Prometheus e Grafana provisionado.
Alertas, perfis opcionais e Loki estão documentados em
[OBSERVABILITY_REMAINING.md](OBSERVABILITY_REMAINING.md), incluindo limitações
e validações ainda pendentes. Tracing distribuído completo continua fora deste âmbito.
A checklist de conclusão está exclusivamente em [IMPLEMENTATION_STATUS.md](IMPLEMENTATION_STATUS.md).

## Inventário e decisão

Todos os serviços já tinham Spring Boot Actuator. Foi acrescentado apenas
`micrometer-registry-prometheus`, uma vez por serviço, sem versão explícita:
o parent Spring Boot 3.5.15 gere a versão. Não foi criado outro starter, registry manual,
exportador legado `simpleclient`, contador HTTP nem binder JVM/Hikari duplicado.

O backend legado e os migradores não pertencem ao reactor/runtime atual e não foram instrumentados.

| Destino Docker | Scrape interno |
|---|---|
| api-gateway | http://api-gateway:9090/actuator/prometheus |
| pickup-service | http://pickup-service:8081/actuator/prometheus |
| customer-service | http://customer-service:8082/actuator/prometheus |
| workforce-service | http://workforce-service:8083/actuator/prometheus |
| identity-service | http://identity-service:8084/actuator/prometheus |
| catalog-service | http://catalog-service:8085/actuator/prometheus |
| pricing-service | http://pricing-service:8086/actuator/prometheus |
| shipment-service | http://shipment-service:8087/actuator/prometheus |

## Dados disponíveis

- `http_server_requests_seconds_count/sum/bucket`: volume, duração e estado HTTP.
  Buckets fixos de 100 ms, 500 ms, 1 s e 5 s limitam o custo de armazenamento.
- `jvm_memory_*`: heap e non-heap, incluindo o pool Metaspace.
- `jvm_gc_*`: atividade e pausas do garbage collector; algumas séries só surgem após um GC.
- `hikaricp_connections*`: pools das sete bases; não se aplica ao Gateway.
- Etiqueta comum `application` com o nome estável do serviço.
- A disponibilidade será calculada pelo futuro Prometheus através de `up`; não há uma
  métrica personalizada que confunda um processo parado com ausência de erros.

As métricas HTTP usam templates de rotas e estado HTTP, não corpos ou headers.
Não são introduzidas etiquetas de NIF, nome, token, utilizador ou correlação.
O Gateway mantém `spring.cloud.gateway.server.webflux.metrics.path-tags.enabled=false`
para não etiquetar caminhos individuais, sem depender da migração de propriedades antigas.
Novas métricas de negócio devem respeitar estes limites; não ativar tags de URI bruta.

## Isolamento

Os microserviços continuam sem portas publicadas; GET/HEAD do scrape são permitidos na rede
Compose de confiança. Não existe autenticação individual do coletor nesta fase.
Isto não isola contentores entre si nem substitui a segurança de produção.

O Gateway tem um listener Actuator separado em 9090, não publicado no host.
A permissão de scrape verifica a porta local real, o método e o caminho.
Na porta pública 8090, `/actuator/prometheus` é recusado mesmo com token válido.
Nenhuma rota encaminha Actuator dos microserviços. `env`, `configprops`, `heapdump`
e o endpoint exploratório `metrics` não são expostos.

A prontidão pública do Gateway passa de `/actuator/health` para `/readyz`, verificando também
Redis; `/livez` verifica a vida do processo. Compose, arranque local e CI foram alinhados.
O health completo continua em 9090/actuator/health, apenas interno.
Ao executar Java fora do Compose, as restrições de publicação Docker não se aplicam.

## Validação reproduzível

Na raiz do projeto:

```powershell
# Auditoria da configuração: não requer Docker Engine em execução.
node scripts/validate-metrics.mjs

# Testes Java, incluindo isolamento real dos dois listeners do Gateway.
.\scripts\mvn-docker.cmd test

# Aplicar as dependências e configurações novas.
.\scripts\compose-dev.cmd up -d --build --wait api-gateway

# Scrapes reais aos oito serviços a partir da rede Docker.
node scripts/validate-metrics.mjs --runtime
```

O teste `PrometheusIsolationTest` inicia listeners reais, verifica JVM/HTTP/Metaspace,
recusa acesso pela porta pública (também com header de porta forjado) e procura sentinelas
de dados privados no scrape. Não depende do Keycloak nem de Redis externos.
Usa `@AutoConfigureObservability` para ativar o exportador Prometheus real, que
`@SpringBootTest` desativa por defeito. Não simula a resposta das métricas.

`validate-metrics.mjs` verifica dependências duplicadas, portas, oito scrapes, Hikari,
ausência de séries duplicadas e não exposição pública. Não cria nem altera registos de negócio.
Respeita `COMPOSE_FILE`; sem essa variável utiliza o Compose de desenvolvimento.
A CI usa o Compose de testes. O E2E autenticado testa adicionalmente a recusa de
`/actuator/prometheus` e `/actuator/env` com token válido.

Não considerar a história concluída apenas por um health check UP ou por esta auditoria estática.
É necessário obter sucesso nos testes Java e na recolha real dos oito serviços.

Referências: [Spring Boot — métricas](https://docs.spring.io/spring-boot/3.5/reference/actuator/metrics.html)
e [listener de gestão](https://docs.spring.io/spring-boot/3.5/reference/actuator/monitoring.html).
Configuração dos testes: [Spring Boot — métricas em testes de integração](https://docs.spring.io/spring-boot/3.5/reference/testing/spring-boot-applications.html).

## P1.4.2 — recolha e consulta no Prometheus

Imagem oficial fixada em `prom/prometheus:v3.13.3`, versão LTS publicada em
[Downloads oficiais](https://prometheus.io/download/). Não é usado `latest`.
O perfil `observability` é opcional: nem os serviços nem o arranque normal dependem do coletor.
Também o coletor pode arrancar sem os serviços, mostrando os destinos indisponíveis.

```powershell
# Não reconstrói nem reinicia os serviços de negócio.
.\scripts\compose-dev.cmd --profile observability up -d --wait prometheus
node scripts/validate-prometheus.mjs --runtime
```

Abrir [Prometheus](http://localhost:9091) para queries e gráficos, ou
[Targets](http://localhost:9091/targets) para ver a recolha de cada serviço.
Não é Grafana: é a interface nativa do Prometheus, já com histórico consultável.

Queries úteis (colar na caixa de expressão; selecionar Graph para evolução temporal):

```promql
# 1 = scrape bem-sucedido; 0 = falhou (não prova que todos os workflows funcionam).
up{job="ltft-services"}

# Memória JVM usada, em MiB, por serviço e área heap/nonheap.
sum by (service, area) (jvm_memory_used_bytes{job="ltft-services"}) / 1024 / 1024

# Pedidos por segundo, por serviço.
sum by (service) (rate(http_server_requests_seconds_count{job="ltft-services"}[5m]))

# Latência média, em segundos (sem tráfego pode não haver resultado).
sum by (service) (rate(http_server_requests_seconds_sum{job="ltft-services"}[5m]))
/
sum by (service) (rate(http_server_requests_seconds_count{job="ltft-services"}[5m]))

# Ligações ativas às bases.
hikaricp_connections_active{job="ltft-services"}
```

As etiquetas `service` e `instance` também existem em `up`, mesmo quando o destino não responde.
`infra/prometheus/targets.yml` contém um único inventário de oito nomes Compose e portas;
estes nomes são resolvidos pelo DNS interno em cada ligação, sem IPs fixos, Docker socket,
credenciais de aplicação ou portas de microserviços publicadas.
É uma lista explícita de serviços, não descoberta automática de contentores arbitrários.
Um novo serviço exige acrescentar o seu destino. Ao contrário da remoção dinâmica de targets,
o destino permanece visível com `up=0` mesmo quando o seu nome deixa de resolver.
Existe ainda um job de auto-monitorização do Prometheus; não duplica os scrapes da aplicação.

### Configuração e limites

Adicionar/alterar no `.env` existente, sem regenerar segredos:

| Variável | Desenvolvimento por omissão |
|---|---|
| `PROMETHEUS_SCRAPE_INTERVAL` | `30s` |
| `PROMETHEUS_SCRAPE_TIMEOUT` | `10s` |
| `PROMETHEUS_RETENTION_TIME` | `7d` |
| `PROMETHEUS_RETENTION_SIZE` | `512MB` |
| `PROMETHEUS_CPUS` | `0.25` CPU |
| `PROMETHEUS_MEMORY` | `256m` (limite do contentor) |
| `PROMETHEUS_GO_MEMORY` | `192MiB` (objetivo do runtime Go) |

Durações aceites: inteiro positivo com unidade (`ms`, `s`, `m`, `h`, `d`, `w`, `y`).
Tamanho: inteiro positivo em MB/GB. O timeout não pode exceder o intervalo.
O entrypoint gera a configuração em `/tmp` e executa `promtool check config` antes de arrancar.
Depois de alterar variáveis, repetir o comando `up -d --wait prometheus` para recriar apenas o coletor.

A retenção aplica o primeiro limite atingido (tempo ou tamanho). **512MB é uma política
de retenção de blocos, não uma quota rígida para todo o volume**: WAL, head e operações
de compactação precisam de margem adicional. Não há uma quota por volume portátil no
Docker Compose/Docker Desktop usado neste projeto. Reservar pelo menos 1GB livre para
este coletor pequeno e acompanhar o crescimento; isto não é uma garantia de teto físico.
Para um teto absoluto será necessário provisionar um filesystem com quota dedicado.
Ver [limitações de armazenamento do Prometheus](https://prometheus.io/docs/prometheus/latest/storage/).

Outros limites: 10 000 amostras e 5MB por scrape, 40 etiquetas por amostra da aplicação,
256 caracteres por valor de etiqueta, 4 queries simultâneas, 500 000 amostras por query,
15s por query e logs com rotação (2 × 5MB). Um scrape que exceda limites falha e marca `up=0`.
O processo corre como utilizador não-root da imagem, filesystem read-only, sem capabilities
nem Docker socket. A UI/API fica apenas em `127.0.0.1:9091`; não tem login nesta fase e é
acessível aos utilizadores/processos locais. APIs administrativas e reload HTTP não são ativadas.

Desenvolvimento guarda histórico no volume `prometheus-data`. `stop prometheus` não apaga
esse volume; `down -v` apaga volumes e não deve ser usado para parar o ambiente de trabalho.
Testes usam projeto separado, armazenamento tmpfs de 256MB, retenção 1h/64MB e scrapes de 5s.
Não partilham histórico nem volumes de desenvolvimento. Os dois ambientes publicam as mesmas
portas de host e não devem correr em simultâneo.

### Validações

```powershell
# Auditoria estática sem acesso ao Docker Engine.
node scripts/validate-prometheus.mjs
# promtool real: defaults, overrides e rejeição de valores inválidos.
node scripts/validate-prometheus.mjs --config-check
# API Prometheus: oito targets, amostras JVM e pelo menos duas recolhas por serviço.
node scripts/validate-prometheus.mjs --runtime
```

O script respeita `COMPOSE_FILE`; por omissão usa desenvolvimento. `--runtime` é só leitura.
`--failure-drill` só é permitido no projeto `gls-management-platform-test`: para Pickup,
verifica `up=0`, volta a arrancá-lo e confirma `up=1`; para o coletor, verifica health dos
oito serviços e readiness do Gateway, depois restaura-o em `finally` e espera amostras novas.
Não altera dados de negócio. Este teste comprova disponibilidade técnica, não substitui
os E2E autenticados dos workflows. A CI executa ambos e limpa apenas o ambiente de testes.

A configuração estática foi validada localmente nos dois Composes. Execução do Prometheus,
promtool e teste de falha ficam pendentes enquanto esta sessão não tiver acesso ao Docker Engine.
O estado e as evidências de aceitação mantêm-se na checklist única em IMPLEMENTATION_STATUS.md.

## P1.4.3 — Grafana com configuração automática

Imagem oficial `grafana/grafana:13.2.1` fixada, com fonte `LTFT Prometheus`
(UID `ltft-prometheus`, URL interna `http://prometheus:9090`, acesso por proxy).
O browser fala apenas com Grafana: não precisa de resolver nomes Docker nem de configurar CORS com Prometheus.

### Arranque e login

Na raiz do projeto, com Docker Desktop iniciado:

```powershell
node scripts/init-grafana-secrets.mjs
.\scripts\compose-dev.cmd --profile observability up -d --wait prometheus grafana
node scripts/validate-grafana.mjs --runtime
```

Abrir [Grafana](http://localhost:3000), utilizador **ltft-admin**.
A password aleatória está no ficheiro local `.secrets/grafana-admin-password`.
Abrir esse ficheiro localmente para copiar a password; não a enviar para chats/logs.
O inicializador não mostra valores e não altera o `.env`, passwords do Keycloak ou bases existentes.
Repeti-lo preserva os dois segredos. Se apenas um ficheiro existir, recusa regeneração parcial.
São credenciais de bootstrap: mudar o ficheiro não redefine a password numa base Grafana já criada.
Não apagar a base nem os segredos como procedimento de recuperação de acesso.

A pasta `.secrets/` fica fora do Git e do contexto de builds Docker. Compose monta os dois
ficheiros como secrets, lidos por `GF_SECURITY_ADMIN_PASSWORD__FILE` e
`GF_SECURITY_SECRET_KEY__FILE`. São ficheiros locais, **não um cofre encriptado**; proteger
as permissões Windows e guardar cópia segura da chave juntamente com backups da base Grafana.
Em POSIX a pasta é criada com modo 0700; os ficheiros read-only são legíveis pelo processo
do contentor através das montagens individuais. Não partilhar a pasta do projeto publicamente.

### Dashboard e alterações reproduzíveis

O dashboard inicial **LTFT — Visão geral dos serviços** é a página inicial e encontra-se
também na pasta **LTFT**. Inclui filtro múltiplo por serviço e painéis de disponibilidade,
volume no período, pedidos/segundo, percentagens 5xx e 4xx separadas, latência média/p95/p99,
heap, Metaspace, utilização/ocupação/espera Hikari, pedidos acima de 5s e pausas GC.
Não apresenta ausência de dados como sucesso. Métricas HTTP dos painéis excluem os endpoints
Actuator; métricas do Gateway e do backend representam camadas diferentes do mesmo pedido,
pelo que não devem ser somadas como se fossem pedidos únicos da plataforma.

Ficheiros fonte:

- `infra/grafana/provisioning/datasources/prometheus.yml`: fonte única, default e não editável na UI.
- `infra/grafana/provisioning/dashboards/default.yml`: provider único com polling de 30s.
- `infra/grafana/dashboards/ltft-overview.json`: dashboard clássico JSON com UID estável.

Editar estes ficheiros para alterar o dashboard distribuído. Não há imports manuais nem plugins externos.
O dashboard provisionado não aceita gravações pela UI; pode ser copiado para um dashboard pessoal,
que fica guardado na base. Alterações locais pessoais só são reproduzíveis noutro ambiente se exportadas
para JSON e acrescentadas aos ficheiros versionados. Mudanças à fonte exigem reinício do Grafana;
o JSON do dashboard é relido periodicamente. `disableDeletion: true` evita que a simples ausência
temporária do ficheiro apague o dashboard provisionado da base.

Abrir diretamente [o painel geral](http://localhost:3000/d/ltft-overview).
Na validação, o dashboard provisionado atualizou através do polling, mas a página inicial
`/d/default-home-dashboard/home` manteve a versão anterior mesmo após reload. Esta cópia
da página inicial pode exigir reinício do Grafana; o link estável acima já apresenta a versão atual.

### Persistência, limites e isolamento

O volume `grafana-data` guarda `/var/lib/grafana`, incluindo SQLite, utilizadores, configurações,
dashboards pessoais e sessões. O histórico de métricas continua no volume do Prometheus, não no Grafana.
Parar/reiniciar normalmente preserva ambos:

```powershell
.\scripts\compose-dev.cmd stop grafana
.\scripts\compose-dev.cmd start grafana
```

Não usar `down -v`: apaga volumes. Testes usam `grafana-test-data` no projeto de testes e ficheiros
`grafana-test-*`, sem partilhar os dados de desenvolvimento; a CI remove apenas os seus volumes.
Como os ambientes usam as mesmas portas de host, não arrancar desenvolvimento e testes em simultâneo.

Interface só em `127.0.0.1:3000`, login obrigatório, registo e acesso anónimo desativados.
É uma conta administrativa **local do Grafana**, não uma integração Keycloak/roles da aplicação.
Sem TLS neste ambiente local. O perfil `observability` é opcional, nenhum serviço depende do Grafana,
e este pode arrancar mesmo com Prometheus indisponível (painéis mostrarão falha/ausência de dados).
Limites por omissão: `GRAFANA_CPUS=0.25`, `GRAFANA_MEMORY=512m`, logs 2 × 5MB.
O limite de memória foi aumentado de 256m para 512m a pedido do utilizador, após
observar utilização próxima de 90%. Isto aumenta a margem disponível, sem confirmar
que a paragem anterior tenha sido causada por OOM. Para aplicar a um contentor existente,
usar `scripts\compose-dev.cmd --profile observability up -d --no-deps --wait grafana`;
`start` ou `restart` não aplicam alterações aos limites do Compose. O volume é preservado.
Não instala plugins nem envia relatórios de utilização; ficheiros de provisioning montados read-only.

### Validação

```powershell
node --test scripts/init-grafana-secrets.test.mjs
node --test scripts/platform-dashboard.test.mjs
node scripts/test-dashboard-promql.mjs
node scripts/validate-grafana.mjs
node scripts/validate-grafana.mjs --queries
node scripts/validate-grafana.mjs --runtime
```

`--queries` valida as expressões do dashboard no Prometheus sem precisar do Grafana.
`--runtime` verifica recusa anónima, login administrativo, fonte única, dashboard provisionado
com as expressões e configuração de ausência de dados atuais, e oito séries `up=1` através
do proxy Grafana. Não imprime segredos nem cria registos.
Se a password foi alterada na UI, o ficheiro de bootstrap deixa de servir para autenticar o teste;
isso não significa que a persistência falhou. Não repor a base para fazer o teste passar.

Na CI, `--restart-check` só aceita o projeto `gls-management-platform-test`: cria um dashboard
temporário não provisionado, recria o contentor, confirma que o mesmo registo e login persistiram,
confirma que a fonte/dashboard provisionados não duplicaram e elimina apenas esse registo de teste.
Em desenvolvimento, verificar manualmente criando um dashboard pessoal e repetindo stop/start.

### P1.4.4 — Leitura e validação do painel geral

O mesmo UID contém agora 15 painéis; não foi criado outro dashboard nem novas métricas.
O filtro Serviço permite seleção múltipla e o seletor temporal controla o período.
O volume usa `increase` no período selecionado, uma estimativa extrapolada dos contadores;
as taxas usam a janela adaptativa `$__rate_interval`. As consultas HTTP selecionam apenas
séries com `uri` iniciado por `/api/`; não abrangem pedidos cuja instrumentação não atribuiu
uma rota API (por exemplo, certas recusas anteriores ao encaminhamento).

- Disponibilidade é o resultado do scrape no fim do período: 1 disponível, 0 indisponível,
  série inexistente sem dados. Não prova que todos os workflows de negócio estejam funcionais.
- Contadores observados sem incremento dão volume/taxa zero. Sem amostras suficientes,
  a consulta fica sem dados, nunca convertida num zero artificial.
- Percentagens 5xx/4xx exigem tráfego observado. Sem erros mas com pedidos, dão 0%; sem
  pedidos, não existe denominador e mostram ausência de dados, tal como as latências.
- p95/p99 são estimativas dos buckets já existentes (100ms, 500ms, 1s, 5s e +Inf),
  não percentis exatos. Um percentil na cauda +Inf fica limitado ao último limite finito,
  5s; o painel de pedidos acima de 5s evidencia essa cauda. Não interpretar 5s como teto real.
- Utilização Hikari = ligações ativas / capacidade máxima, por serviço e pool. Uma pool
  ociosa pode mostrar 0%; Gateway sem Hikari não recebe uma pool fictícia com valor zero.
- Heap e Metaspace são áreas JVM, não consumo total de memória ou CPU dos contentores.

Os gráficos não unem lacunas. Os cartões usam «Sem dados»; gráficos vazios podem apresentar
o texto nativo «No data» do Grafana. Um erro de consulta continua a ser um erro, não zero.

Validação em 11/09/2026: seis testes de estrutura aprovados; 15 consultas aceites pelo
Prometheus real; login, dashboard atualizado e oito serviços consultados pelo Grafana aprovados.
Verificação no browser confirmou a nova disposição, disponibilidade, zeros reais e ausência
de percentagem sem tráfego. A página inicial antiga foi detetada e o link estável confirmado.

`test-dashboard-promql.mjs` avalia as expressões do próprio JSON com séries determinísticas
usando `promtool` na imagem Prometheus do Compose, sem iniciar/parar os serviços de negócio.
Cobre ausência, amostras insuficientes, zero pedidos, zero erros, 5% de erros, p95/p99 conhecidos,
pool ociosa e serviço indisponível. Está ligado à CI, mas a execução nesta sessão ficou bloqueada
pelo acesso negado ao Docker Engine. Posteriormente o utilizador enviou `SUCCESS` do contentor
promtool, fechando essa validação e P1.4.4. O fixture fica em `work/`.

Referência para as aproximações: [histogramas Prometheus](https://prometheus.io/docs/practices/histograms/).

## P1.4.5 — Correlacionar logs entre serviços

Existe um único identificador: header `X-Correlation-ID`, campo de diagnóstico `traceId`.
O Gateway aceita apenas um valor de 1–100 caracteres `[A-Za-z0-9._:-]`; valores ausentes,
duplicados ou inválidos são substituídos por UUID. Não é uma credencial, garantia de unicidade
global ou identidade do utilizador. Nunca colocar NIFs, passwords ou outros dados pessoais nesse header.

`libs/platform-observability` partilha a política e os componentes servlet/RestClient,
sem adicionar MVC ou Tomcat ao Gateway. O filtro servlet é registado uma única vez, antes
da segurança, independentemente da validação JML. `platform-security` usa o interceptor
para a sua consulta JML; o serviço Identity não recebe dependências de segurança circulares.

Percursos cobertos:

- Gateway → serviço de destino: header do pedido validado pelo filtro já existente.
- Gateway → Identity (JML): header explícito na consulta WebClient.
- Serviços → Identity (JML): interceptor no cliente interno da biblioteca de segurança.
- Catálogo → Clientes; Envios → Clientes e Preços: mesmo interceptor nos clientes existentes.

Nos serviços servlet, o identificador fica no MDC durante cada dispatch e é restaurado
em `finally`, inclusive quando ocorre uma exceção. Redispatch ASYNC/ERROR reutiliza o atributo
do pedido e repõe o contexto na thread correspondente. Não se propaga implicitamente para
executores arbitrários, tarefas agendadas ou futuros workflows assíncronos fora do servlet;
esses percursos exigirão propagação explícita. Os workflows atuais são síncronos.
No Gateway, contexto Reactor e variáveis locais por pedido evitam ThreadLocal/MDC partilhado
entre eventos reativos. IDs não são etiquetas Prometheus.

Exemplos de eventos (sem dados de negócio):

```text
request.completed traceId=<referência> scope=api method=GET status=200 durationMs=...
internal.response traceId=<referência> target=identity-service status=200 durationMs=... error=none
request.error traceId=<referência> status=503
```

`internal.response` mede até à obtenção dos headers HTTP, não a desserialização completa do corpo.
No Gateway, uma falha ainda não convertida em HTTP pode terminar com `status=0`; o evento
`request.error` seguinte contém o estado definido pelo tratador. A correlação não classifica
por si só um resultado fiscal ou a decisão JML; essa instrumentação pertence a P1.4.6.

As respostas servlet, incluindo erros de segurança, incluem o header. O Gateway conserva
também `traceId` no JSON de erro existente, mantendo coerência mesmo se um backend devolver
um header diferente. Erros HEAD têm referência no header, sem exigir corpo.
Não foram alterados os DTOs de erro de todos os serviços internos: a referência interna é o header.

Não se registam corpos, URLs, queries, cabeçalhos, JWTs ou mensagens/stack traces de exceções
nos novos eventos. Foram removidos dumps de exceções dos tratadores globais de Catálogo e Preços,
porque podiam incluir valores de validação/SQL. Os restantes logs de aplicação no mesmo dispatch
usam o MDC através do padrão de logging. Não ativar wiretap, dumps HTTP, SQL/bind parameters
ou logs DEBUG/TRACE indiscriminadamente: componentes terceiros podem expor dados nesses modos.
O interceptor é aplicado apenas aos clientes internos, não globalmente ao VIES/Keycloak.
Loki, armazenamento adicional e tracing distribuído não são introduzidos nesta história.

### Validação antes de fechar

Na raiz do projeto:

```powershell
node --test scripts/correlation-contract.test.mjs
.\scripts\mvn-docker.cmd -pl libs/platform-observability,libs/platform-security,services/api-gateway -am test
```

Depois da suite direcionada, executar o reactor completo para confirmar os consumidores:

```powershell
.\scripts\mvn-docker.cmd test
```

Os testes Java cobrem política de IDs, referência após reset/erro, ordem do filtro,
restauro/limpeza de MDC, 64 pedidos servlet concorrentes com chamadas internas e 64 pedidos
reativos atravessando schedulers. Incluem sentinelas de token/query/corpo/exceção que não podem
aparecer nos logs, além do percurso JML e do header/JSON normalizado pelo Gateway.

Para aplicar, reconstruir os oito serviços sem remover volumes (o perfil de monitorização não é necessário):

```powershell
.\scripts\compose-dev.cmd --parallel 1 build api-gateway identity-service customer-service pickup-service workforce-service catalog-service pricing-service shipment-service
.\scripts\compose-dev.cmd up -d --wait api-gateway identity-service customer-service pickup-service workforce-service catalog-service pricing-service shipment-service
$env:E2E_CORRELATION_LOGS = 'true'
node scripts/gateway-e2e.mjs
```

O E2E usa `E2E_USERNAME`/`E2E_PASSWORD` já configurados para a conta de testes, nunca valores
versionados. A extensão de correlação faz apenas GETs e usa a sessão OIDC existente: três pedidos
concorrentes e um pedido inválido. Verifica headers, JSON de erro e o mesmo ID nos logs de
Gateway/Identity/Clientes; procura token/password e sentinelas sem imprimir os logs em caso de falha.
Está ativa na CI com o Compose de testes. O restante E2E conserva os seus testes anteriores,
incluindo consulta VIES e saturação do rate limiting. Não o executar como teste de carga permanente.

Para procurar manualmente uma referência copiada do header/erro:

```powershell
.\scripts\compose-dev.cmd logs --no-color --since 10m api-gateway identity-service customer-service | Select-String -SimpleMatch 'traceId=REFERENCIA'
```

Estado de P1.4.5: três testes estáticos aprovados e sintaxe Node aprovada. O utilizador confirmou
depois `BUILD SUCCESS` para a suite Java direcionada e autorizou P1.4.6. O E2E correlacionado
após rebuild mantém-se pendente, sem ser confundido com a aprovação dos testes Java.

## P1.4.6 — Métricas de dependências JML e VIES

A implementação acrescenta timers de resultados limitados, sem duplicar contadores HTTP nem
registar dados pessoais: JML nos chamadores; validações lógicas e tentativas VIES no customer-service.
O dashboard mantém o mesmo UID, agora com 20 painéis/24 consultas. Os cinco painéis novos
separam duração, falhas técnicas, decisões de acesso, resultados fiscais e retries.

Contrato, interpretação, testes e comandos em [JML_VIES_METRICS.md](JML_VIES_METRICS.md).
A checklist única em [IMPLEMENTATION_STATUS.md](IMPLEMENTATION_STATUS.md) distingue implementação,
testes estáticos, testes Java/promtool e exposição real após rebuild. Não dar o ponto como fechado
apenas porque as queries são aceites: sem serviços reconstruídos, as séries novas não existem.

Referências: [provisioning oficial](https://grafana.com/docs/grafana/latest/administration/provisioning/),
[secrets em Docker](https://grafana.com/docs/grafana/latest/setup-grafana/configure-docker/) e
[persistência Docker](https://grafana.com/docs/grafana/latest/setup-grafana/installation/docker/).
