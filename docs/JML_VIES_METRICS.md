# P1.4.6 — Métricas JML e VIES

Objetivo: distinguir uma decisão de sessão, uma resposta fiscal negativa e uma falha técnica. A instrumentação não altera quem é autorizado nem substitui os logs correlacionados de P1.4.5.

## Contrato de métricas

Cada família é um timer Micrometer. O Prometheus expõe `_seconds_count` (operações concluídas), `_seconds_sum` (duração acumulada em segundos) e `_seconds_max` (máximo na janela de publicação do timer, não máximo histórico). Não existem counters paralelos a duplicar estes totais nem histogramas adicionais.

| Família exportada, antes do sufixo | O que mede | Resultados (`outcome`) |
| --- | --- | --- |
| `ltft_jml_requests` | Consulta à identidade/JML, no serviço chamador | `allowed`, `denied`, `timeout`, `error`, `cancelled` |
| `ltft_vies_requests` | Validação lógica entregue ao cliente VIES, incluindo tentativas e espera entre retries | `valid`, `invalid`, `timeout`, `error`, `busy`, `interrupted` |
| `ltft_vies_attempts` | Tentativa efetivamente feita ao fornecedor, incluindo leitura/interpretação da resposta | `valid`, `invalid`, `timeout`, `error` |

Exemplo completo: `ltft_vies_attempts_seconds_count{service="customer-service",outcome="timeout"}`. A etiqueta `service` e o `job="ltft-services"` são acrescentados pela recolha; `application` é a etiqueta comum da aplicação.

Só `outcome`, de um conjunto fechado, é acrescentado pela instrumentação. Não há NIF, nome, morada, utilizador, token, password, mensagem de exceção nem identificador de correlação nas etiquetas. O identificador de correlação pertence aos logs, não às séries temporais.

Os resultados são pré-registados para permitir distinguir zero observado de ausência de instrumentação. O contador aumenta na conclusão; operações ainda em curso não entram na duração média apresentada. O contador de cada serviço reinicia com o processo; as consultas usam `rate`/`increase` para tratar esses reinícios.

### Interpretação dos resultados

- JML `denied` é uma decisão negativa de sessão/autorização, não indisponibilidade técnica. `timeout` e `error` representam falhas técnicas. `cancelled` é mostrado à parte e não conta como falha técnica no painel percentual.
- VIES `invalid` é uma resposta fiscal negativa, não um erro de comunicação. Uma validação local rejeitada, um particular ou uma operação fora do âmbito VIES que não consulta o fornecedor não incrementam estas métricas.
- VIES lógico `busy` significa rejeição pelo limite local de consultas simultâneas; não implica uma tentativa de rede. `interrupted` indica interrupção da validação. Ambos contam como validações tecnicamente não concluídas no painel percentual.
- Um timeout seguido de retry bem-sucedido produz tentativas `timeout` + `valid`, mas apenas uma validação lógica final `valid`. Assim, o sucesso final não esconde falhas intermédias.
- Esgotados os retries, o resultado lógico representa a última falha; timeouts anteriores continuam nas tentativas. A regra existente de não repetir HTTP 4xx mantém-se, também para HTTP 408.
- Timeout é identificado por tipos de falha de transporte, HTTP 408/504 e pelo código VIES exato `TIMEOUT`; mensagens externas nunca são etiquetas. Outros erros de protocolo, corpo vazio ou ausência da decisão são `error`, não resultado fiscal negativo.
- JML `allowed` ausente/nulo não é `false`: é resposta inválida, registada como erro técnico, com 503 no Gateway e recusa fail closed nos serviços. Credenciais rejeitadas antes de consultar JML não incrementam estes timers; usar também os indicadores HTTP/logs de segurança.
- São consultas por serviço/camada, não utilizadores nem pedidos de negócio únicos. Não somar as chamadas JML do Gateway às do backend como se fossem pessoas distintas. Não somar tentativas VIES a validações lógicas.

## Painel Grafana

O dashboard existente `ltft-overview` mantém o UID e os 15 painéis de P1.4.4. P1.4.6 acrescenta apenas cinco painéis (IDs 16–20), sem uma segunda dashboard ou nova fonte de dados:

1. **JML / VIES — duração média por etapa:** JML, validação lógica VIES e tentativa VIES em séries separadas. A fórmula é `rate(sum) / rate(count)`, por serviço, apenas quando o denominador é positivo.
2. **JML / VIES — falhas técnicas (%):** JML `timeout|error`; VIES lógico `timeout|error|busy|interrupted`; tentativas `timeout|error`. `denied` e `invalid` ficam fora dos numeradores.
3. **JML — resultados no período:** consultas por resultado, incluindo recusas, timeouts e cancelamentos.
4. **VIES — validações no período:** resultado final das validações lógicas, distinguindo resposta fiscal e falha técnica.
5. **VIES — tentativas no período:** resultados de todas as tentativas, incluindo retries que recuperaram posteriormente.

As médias incluem todos os resultados concluídos da respetiva família, também rejeições rápidas/cancelamentos. Não representam exclusivamente tempo de rede: a validação VIES inclui espera/backoff, enquanto a tentativa inclui a chamada e a interpretação da resposta. Estes tempos sobrepõem-se e não devem ser somados. Não são p95/p99; não há histogramas de dependências para calcular esses percentis.

Os painéis respeitam os filtros existentes de serviço e período. Os volumes usam `increase` no período selecionado e podem ser fracionários por extrapolação. As médias e percentagens usam a janela adaptativa `$__rate_interval`.

**Zero não é ausência:** uma série observada sem incremento mostra volume zero. Uma percentagem de falhas zero exige consultas observadas sem falhas; sem consultas não há média nem percentagem definida. Ausência de séries aparece como `Sem dados`; não se usa `or vector(0)` nem se unem lacunas nos gráficos. Serviço parado continua a ser identificado pelo painel de disponibilidade. Serviços que não consultam VIES terão zero ou ausência nas métricas VIES, conforme tenham ou não essa instrumentação.

Foram adicionadas nove consultas, totalizando 24 no dashboard. Usam agregações por serviço/resultado, sem novos histogramas ou etiquetas de elevada cardinalidade. Isto não mede nem resolve utilização de memória do contentor Grafana; a monitorização de contentores continua separada.

## Diagnóstico rápido

- JML lento/timeout e nenhuma tentativa VIES: investigar primeiro a comunicação com o serviço de identidade; o pedido pode não chegar à validação fiscal.
- JML `denied` com comunicação rápida: confirmar a sessão/permissões. Não classificar automaticamente como falha de rede.
- VIES `invalid`, sem timeout/error: houve resposta fiscal negativa. Não é evidência de indisponibilidade do fornecedor.
- VIES final `valid`, mas tentativas `timeout`/`error`: os retries recuperaram; observar se essa degradação persiste.
- Validação lógica VIES mais lenta que cada tentativa: verificar tentativas repetidas e espera/backoff. Não atribuir a diferença toda ao Gateway.
- VIES `busy` sem novas tentativas: verificar concorrência local e consultas ainda em curso; não aumentar limites sem medir.

## Validação

Na pasta do projeto:

```powershell
node --test scripts/platform-dashboard.test.mjs
node --test scripts/dependency-metrics-contract.test.mjs scripts/correlation-contract.test.mjs
.\scripts\mvn-docker.cmd -pl "libs/platform-observability,libs/platform-security,services/api-gateway,services/customer-service" -am test
node scripts/test-dashboard-promql.mjs
node scripts/validate-grafana.mjs --queries
node scripts/validate-grafana.mjs --runtime
```

O teste estrutural verifica a continuidade do dashboard, filtros, distinção zero/ausência e separação de resultados. O teste PromQL usa as expressões reais do JSON versionado e séries determinísticas em `promtool`, sem contactar o VIES nem alterar clientes. Inclui `denied`, resposta fiscal `invalid`, timeout JML sem falha VIES, retry com sucesso final, rejeição `busy` sem tentativa, durações conhecidas e timers observados mas ociosos.

`test-dashboard-promql.mjs` requer Docker e cria apenas um contentor transitório de Prometheus/promtool e uma fixture em `work/monitoring-tests`. `--queries` confirma que as consultas são aceites pelo Prometheus real, mas uma resposta vazia não comprova instrumentação em runtime. `--runtime` confirma a configuração carregada no Grafana; também não substitui testes dos produtores Java nem um pedido autenticado após reconstrução dos serviços.

Depois de reconstruir os serviços alterados, aguardar pelo menos duas recolhas e efetuar uma validação autorizada pelo frontend. Confirmar incrementos em JML e, quando aplicável, VIES. Os casos de erro/retry devem ser validados de forma determinística nos testes Java/PromQL, não provocando indisponibilidade do VIES real. Consultas de teste ainda não executadas não devem ser marcadas como aprovadas; os resultados e pendências são registados em `IMPLEMENTATION_STATUS.md`.

O código comum também é usado pelos restantes serviços: executar o reactor completo antes de
consolidar/versionar (`scripts\mvn-docker.cmd test`). Para aplicar sem apagar volumes, com builds
sequenciais para limitar consumo no ambiente de desenvolvimento:

```powershell
.\scripts\compose-dev.cmd --parallel 1 build api-gateway identity-service customer-service pickup-service workforce-service catalog-service pricing-service shipment-service
.\scripts\compose-dev.cmd up -d --wait api-gateway identity-service customer-service pickup-service workforce-service catalog-service pricing-service shipment-service
node scripts/validate-metrics.mjs --runtime
```

O scrape direto exige apenas labels `application` e `outcome`, valores finitos/não negativos,
um timer por resultado conhecido e o serviço correto como produtor. Rejeita etiquetas adicionais
e séries duplicadas sem imprimir conteúdos potencialmente sensíveis. O arranque sem tráfego
tem contagens zero pré-registadas; Identity não faz uma consulta JML recursiva a si próprio.

Depois de uma validação NIF autenticada que consulte VIES (ou do E2E Gateway já existente):

```powershell
node scripts/validate-metrics.mjs --runtime --dependency-traffic
```

Este modo exige JML permitido no Gateway/Clientes e pelo menos uma validação/tentativa VIES,
mas não exige sucesso fiscal nem disponibilidade do fornecedor: `invalid`, `timeout` ou `error`
também comprovam que a chamada foi medida. Na CI corre logo após `security-e2e.mjs`, que já
invoca o E2E Gateway e a consulta VIES com a conta temporária; não há uma segunda autenticação
nem um segundo pedido externo só para gerar métricas.

Verificações em 14/09/2026: 15 testes Node e a configuração dos serviços em dev/test aprovados; as 24
expressões aceites pelo Prometheus em execução. A suite Java de P1.4.6 ficou bloqueada por
acesso negado ao Docker, e não há confirmação de promtool atualizado ou produtores após rebuild.
P1.4.6 permanece aberto até essas validações. O `BUILD SUCCESS` enviado anteriormente pelo
utilizador pertence à suite direcionada de P1.4.5.

A tentativa `validate-grafana.mjs --runtime` não obteve readiness. A verificação independente
de `http://127.0.0.1:3000/api/health` devolveu `ECONNREFUSED`; a apresentação dos painéis
fica pendente de o Grafana estar ligado. Não foi atribuída esta situação a OOM nem alterada
a memória do contentor. Prometheus continuava acessível para validar as consultas.

Referência: [timers Micrometer](https://docs.micrometer.io/micrometer/reference/concepts/timers.html)
já incluem contagem e duração; por isso não são adicionados counters redundantes.
