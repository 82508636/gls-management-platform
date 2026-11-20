# Validação do circuito de envio — 17 de novembro de 2026

Executado com `compose.test.yaml`, bases PostgreSQL e Keycloak temporários e
isolamento verificado por `scripts/assert-test-isolation.mjs`. O cenário usa
identificadores aleatórios e remove as suas próprias fixtures.

## Resultado

- Aprovado: autenticação, cliente e dados de recolha, destino final, serviço
  elegível, tabela, escalão de peso, taxa, IVA e total.
- Aprovado: criação no formulário, pesquisa, consulta e atualização da página;
  snapshot, mercadoria, despesas, preferências de notificação e valores mantidos.
- Aprovado: repetição da mesma operação sem duplicação, rejeição de preço
  desatualizado, revalidação na edição, histórico e edições concorrentes.
- Não executado: envio real de notificações e emissão de guias e etiquetas;
  a infraestrutura local de correio/fila não implementa esses fluxos.

Uma primeira execução detetou `ERR_ALPN_NEGOTIATION_FAILED` no Chromium ao
reenviar o corpo de um `Request` clonado em HTTP/1.1. O frontend passou a
reconstruir os corpos como bytes antes de os enviar. A compilação, os testes de
recuperação de escrita e a execução completa no navegador passaram após a correção.

Após a correção, uma execução registou `504` no gateway e timeout de Envios para
Preços; o serviço de Preços terminou a resposta depois do prazo. A repetição
concluiu, mas a causa do atraso não foi demonstrada. Houve também erros 503/504
transitórios em chamadas auxiliares durante a execução aprovada. Assim, estes
resultados não provam estabilidade sob carga nem garantem ausência de falhas.

## Repetição com prazos maiores

Em `compose.test.yaml`, apenas no ambiente isolado: identidade no gateway 8 s,
leitura entre Envios e Preços 12 s, limite de circuito do gateway 18 s e
timeout HTTP global do gateway 20 s. Os valores podem ser substituídos pelas
variáveis `TEST_*` correspondentes; as definições da aplicação de trabalho não
foram alteradas.

O mesmo cenário completo passou, incluindo repetição idempotente, consulta após
refresh, preços desatualizados e edição concorrente. Não foram observados 503 ou
504 nos logs do gateway nessa execução. A criação registou 2.889 ms no gateway,
2.797 ms no serviço de Envios e 328 ms na chamada de Envios a Preços. Os tempos
são de um único pedido, não são uma medição de capacidade ou de percentis. Uma
amostra pontual de `docker stats` durante o início do teste mostrou 85,06% CPU
no gateway; não demonstra, por si só, a causa de atrasos anteriores. Algumas
consultas abortadas pelo navegador corresponderam a pedidos cancelados, não a
503/504. Guias e notificações continuam fora do teste.
