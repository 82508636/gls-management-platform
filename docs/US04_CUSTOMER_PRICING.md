# US04 — Tabela aplicável por cliente

## Decisão confirmada

Cada cliente tem uma única tabela associada no perfil. Uma tabela geral pode ser partilhada explicitamente por vários clientes, mas nunca é utilizada como fallback. Datas sobrepostas não criam prioridade: só conta a associação do cliente. Não há escolha pela primeira tabela, versão mais recente ou preço mais baixo.

## Implementação

- A associação é propriedade do serviço de preços (`customer_pricing_plans`). A chave primária `customer_id` impede múltiplas associações. A revisão impede sobrescrever uma alteração concorrente sem a detetar. A associação pode ser removida explicitamente.
- A ficha Editar cliente e a conta do cliente mostram a tabela. Apenas ADMIN a pode alterar; os restantes perfis internos autorizados podem consultá-la.
- A criação de clientes não associa uma tabela implicitamente. Depois de criar o cliente, configure-a na ficha.
- Para cada cálculo, o backend verifica o cliente ativo, a associação, o estado da tabela e a validade inclusiva na data do envio. A criação do envio pode omitir `pricingPlanId`; se o fornecer, tem de corresponder à associação atual.
- Serviços disponíveis = serviços ativos elegíveis para país/código postal do destino final ∩ serviços com pelo menos um preço de escalão configurado na tabela associada. Uma célula null não configura um preço; zero configura. O escalão concreto é verificado ao calcular o peso, sem saltar células vazias.
- A interface mostra código, designação e versão da tabela e a cotação de venda. Os custos/ganhos não são inventados.
- A API de envios grava o ID, código, versão e os valores devolvidos pelo serviço de preços. Consultar envios antigos não volta a calcular os valores.
- Associação inexistente, arquivada, fora da validade ou diferente da indicada bloqueia o cálculo com mensagem explícita. Não é alterada automaticamente nenhuma associação existente.

## Contratos

- `GET /api/pricing/customers/{id}/plan`
- `PUT /api/pricing/customers/{id}/plan` — `{planId: UUID|null, revision: number}`; ADMIN.
- `GET /api/pricing/customers/{id}/services?shipmentDate=YYYY-MM-DD&country=PT&postalCode=...`
- `POST /api/pricing/customers/{id}/quote` — cálculo com cliente, serviço, data, destino e peso.
- `GET /api/pricing/customers/{id}/quote?...` — pré-visualização sem efeitos laterais e sem cache HTTP, cancelável enquanto se altera o peso; não utiliza o mecanismo de recuperação de gravações.
- Os dois endpoints internos de cotação também exigem cliente e destino; não permitem contornar a associação.

## Limite do formulário alargado

O novo compositor continua com Gravar desativado enquanto a persistência de todos os seus campos adicionais estiver pendente. A US04 liga a associação, os serviços e o cálculo nesse compositor; não passa a descartar silenciosamente campos como despesas, motorista, viatura ou notificações. A criação pela API já resolve e persiste a tabela e os valores aplicados.

## Testes

- CustomerPricingTest: ausência de associação, sobreposição sem fallback, tabela indicada incorreta, validade, arquivo, remoção e cliente inativo.
- CustomerPricingSecurityTest: consulta autenticada, escrita apenas por ADMIN e mensagem de falta de tabela.
- ServicePricesTest: só serviços ativos elegíveis com preços; alteração concorrente de associação rejeitada; null versus zero.
- ShipmentServiceTest: criação sem tabela manual copia a identificação da tabela resolvida e os valores; snapshots anteriores não mudam.
- `scripts/us04-browser-check.mjs`: associação no perfil, filtragem, identificação, cotação e bloqueio sem tabela (APIs isoladas).
- `scripts/us04-integration-check.mjs`: stack local real com fixtures próprias e limpeza por IDs/nomes exatos.

### Validação em 12/10/2026

- Build do frontend e imagens de pricing/shipment concluídos; migração V5 aplicada com sucesso.
- Última execução Java: CustomerPricingTest (2), CustomerPricingSecurityTest (5) e ServicePricesTest (6), sem falhas. Teste isolado do browser aprovado.
- A validação integrada não está concluída: o gateway devolveu 503 na verificação de acesso e 504 na criação do cliente temporário. O customer-service concluiu essa criação após o timeout; o registo e o destinatário de teste foram identificados e removidos explicitamente. Não considerar este teste aprovado.
- Stack e frontend arrancados; frontend e gateway responderam HTTP 200. Isto não comprova ausência de falhas nas operações autenticadas.
