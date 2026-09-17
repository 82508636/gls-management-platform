# P1.4.7–P1.4.10 — operação e validação local

## Comandos (na raiz do repositório)

```powershell
node scripts/monitoring.mjs start
node scripts/monitoring.mjs start --logs
node scripts/monitoring.mjs sample --logs
node scripts/monitoring.mjs stop --logs
```

Sem `--logs`, apenas Prometheus/Grafana são alterados. `stop` não executa
`down`, não elimina volumes e não altera microserviços. O perfil principal é
`monitoring`; `observability` continua como alias compatível (os mesmos contentores,
sem duplicação). Loki/Alloy/proxy pertencem apenas ao perfil `logging`.
O arranque normal não inclui nenhum destes perfis.

Grafana: http://localhost:3000/d/ltft-overview (visão geral),
http://localhost:3000/d/ltft-alerts (alertas) e
http://localhost:3000/d/ltft-logs (logs).
As credenciais mantêm-se em `.secrets`; o script preserva credenciais existentes.

## Alertas

As regras são avaliadas pelo Prometheus e aparecem no dashboard **LTFT — Alertas**.
Não são regras geridas pelo Grafana Alerting e não existem notificações externas.
`pending` significa tolerância em curso; `firing`, problema persistente.
A tabela sem linhas não prova saúde: confirmar o painel de recolha abaixo.
Um erro da fonte de dados também não equivale a ausência de alertas.

Configurar em `.env` e recriar apenas o Prometheus:

```powershell
.\scripts\compose-dev.cmd --profile monitoring up -d --no-deps --force-recreate prometheus
```

- `ALERT_DOWN_FOR=3m`: indisponibilidade de um alvo fixo.
- `ALERT_FOR=5m`: tolerância dos restantes alertas.
- `ALERT_ERROR_RATIO=0.05`: fração de respostas HTTP 5xx.
- `ALERT_LATENCY_SECONDS=2`: p95 HTTP estimado dos buckets existentes.
- `ALERT_MEMORY_RATIO=0.90`: heap ou Metaspace com máximo conhecido.
- `ALERT_MIN_REQUEST_RATE=0.1`: tráfego mínimo, pedidos/segundo, para erros/latência.

Erros/latência usam janela de 5 minutos e apenas rotas /api/.
JVM não mede a memória total Docker. Máximos desconhecidos não originam
percentagens fictícias. Não há alertas de CPU/contentor nesta história.
Cada regra tem serviço, gravidade e instruções de diagnóstico.

## Logs e fronteira de segurança

Alloy descobre os oito serviços pelo projeto e etiquetas Compose. A aplicação
continua a escrever no stdout normal; não existe driver Loki na aplicação nem
dependência de arranque do coletor. Quando Loki falha, há retries limitados e
eventual perda de logs centralizados, sem bloquear pedidos da aplicação.

Apenas os eventos revistos `request.completed` e `internal.response` são
centralizados. O pipeline reconstrói campos seguros; não envia mensagens livres,
stack traces, SQL, bodies ou cabeçalhos. Os restantes logs continuam disponíveis
via Docker. Testes usam sentinelas falsas para detetar fugas, não credenciais reais.

Etiquetas Loki: apenas `service` e `level`. `traceId` é pesquisado no conteúdo,
não indexado como etiqueta. No dashboard escolher serviço/nível e colar o
identificador da resposta no campo traceId.

Alloy não monta o socket Docker. Um proxy HAProxy tem acesso ao socket e aceita
apenas GET de descoberta, logs e metadados. Está numa rede interna exclusiva com
Alloy, sem portas publicadas, sem exec/archive/mutações.
**Limitação importante:** Docker inspect é necessário para descodificar os logs
(Tty) e pode conter variáveis de ambiente. O proxy/coletor são componentes de
confiança; montar o socket com :ro não é uma fronteira de autorização por si só.
Não publicar esta rede, não a partilhar com aplicações não confiáveis. Esta
configuração é local, não um desenho aprovado para produção.

## Recursos e persistência

Limites padrão:
- Prometheus: 256 MiB, 0.25 CPU; Grafana: 512 MiB, 0.25 CPU.
- Loki: 512 MiB, 0.25 CPU; Alloy: 160 MiB, 0.20 CPU; proxy: 32 MiB, 0.10 CPU.
- Loki: tmpfs **128 MiB** (limite duro), retenção máxima 24 horas, streams/linhas/
  consultas limitados, sem WAL. Ao parar/recriar Loki, perde-se este histórico
  temporário. Não é um arquivo de auditoria. A RAM do tmpfs também conta para o
  limite do contentor; não é memória adicional gratuita.
- Grafana e Prometheus conservam os volumes de desenvolvimento existentes.
  A retenção Prometheus de 512 MB é alvo de blocos, não quota total do disco.
- Os logs internos dos três novos componentes rodam a 2 × 5 MB.

Medição real de 17/09/2026, sem microserviços LTFT ligados, após testes sintéticos:
Grafana 329 MiB, Prometheus 94.36 MiB, Loki 54.06 MiB, Alloy 33.41 MiB,
proxy 12.71 MiB: cerca de **524 MiB** no total, sem contar overhead da VM Docker.
CPU observada: 6.87%, 0.55%, 0.95%, 0.24%, 0% respetivamente (uma amostra,
não benchmark). Valores aumentam com carga e consultas. Não extrapolar estes
valores como consumo com tráfego real. Repetir `sample --logs` no cenário desejado.

## Validações reproduzíveis

```powershell
node --test scripts/monitoring-contract.test.mjs
node scripts/validate-prometheus.mjs --config-check
node scripts/test-alerts.mjs
node scripts/test-dashboard-promql.mjs
node scripts/validate-logging.mjs
node scripts/monitoring.mjs start --logs
node scripts/test-alerts-runtime.mjs
node scripts/test-logging-runtime.mjs
```

Os dois testes runtime criam apenas fixtures Docker temporárias com nomes UUID e
removem-nas no finally. O teste de alertas cria uma fonte Prometheus temporária no
Grafana e remove-a: simula up → down → firing → recuperação sem parar serviços
existentes. O de logs comprova transporte, procura, filtragem e ACL do proxy.
São testes sintéticos, **não substituem um pedido autenticado à aplicação**.

CI: a suite existente de segurança/correlação executa antes da monitorização;
repete Gateway autenticado com monitorização ligada, verifica emissão JML/VIES
e depois pára só monitorização e verifica readiness da aplicação. Usa o projeto
`gls-management-platform-test`, nunca volumes de desenvolvimento.

Resultados locais de 17/09/2026:
- PASS Java: platform-observability, platform-security, api-gateway e customer-service
  com -am; BUILD SUCCESS, 5m18s.
- PASS 15 testes de contratos anteriores + 4 contratos de monitorização.
- PASS 15 cenários PromQL e 8 cenários de regras de alerta.
- PASS configuração real Prometheus (5 regras), Loki, Alloy e HAProxy.
- PASS dashboards/fontes provisionados, transporte de logs, identificação e filtragem.
- PASS falha controlada sintética, alerta consultado via Grafana e recuperação.
- PENDENTE execução completa E2E autenticada dos oito serviços/CI desta revisão.
  O host tinha ~550 MiB livres em 8 GiB; não foi arrancada a stack completa.
  Não considerar P1.4.9 totalmente fechado antes dessa execução.
