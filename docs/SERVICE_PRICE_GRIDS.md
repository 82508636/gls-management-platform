# Preços por serviço e destino final

- Os grupos e serviços vêm exclusivamente do catálogo. As colunas usam UUIDs de serviço, não correspondências de designação/código.
- A tabela de preços permite editar escalões de kg e valores diretamente na grelha. Guardar um grupo é atómico e exige ADMIN, tabela em rascunho e revisão atual.
- Células vazias são `null`: não significam zero e não são substituídas pelo preço de outro escalão. Zero explícito é permitido. Pesos positivos, únicos e crescentes; adicional arredondado para cima por passo de kg.
- A nova persistência é `service_price_groups`, migração pricing V3. As antigas `pricing_routes` são preservadas sem migração automática, pois não possuem uma associação comprovada ao serviço. A criação de novas rotas pela API foi bloqueada.
- `GET /api/operational-services/eligible?country=PT&postalCode=4620-675&customerId=...` usa apenas o destino final, zonas ativas, serviço/grupo ativos e restrições existentes de cliente/agência.
- Padrões postais: correspondência exata, prefixo português de quatro dígitos para CP completo de sete dígitos e wildcard explícito `*`. Espaços/hífens são normalizados; país tem de corresponder. Sem zona correspondente, o serviço não está disponível.
- O formulário invalida o serviço ao alterar o destino ou cliente. A criação no backend consulta novamente a elegibilidade através do novo cálculo interno, antes de registar o destinatário/envio.
- A cotação usa tabela ativa/válida na data, serviço elegível, escalões de peso real, combustível e IVA da tabela. Preços específicos por zona/cliente, fator volumétrico por serviço e outras taxas ainda não fazem parte desta alteração. Inputs de dimensões são rejeitados no novo fluxo de cotação para não serem silenciosamente ignorados.
- O formulário completo de envio continua em preparação (gravação bloqueada): faltam persistência dos restantes campos e seleção definitiva da tabela. Esta alteração não pretende concluir esse trabalho.

## Verificação

`scripts/pricing-create-ui-check.mjs`: grelha, criação, validação de datas, conflito, células vazias (API simulada).

`scripts/service-prices-e2e.mjs`: APIs locais reais, catálogo/zonas, grelha persistente, revisão, ativação, destino errado, preço ausente e envio válido. Dados de teste identificados por marcador aleatório e removidos em finally. Não executa em produção.

Testes Java: `PostalCodeMatcherTest`, `OperationalServiceServiceTest`, `ServicePricesTest`, `ShipmentServiceTest`.

Validação em 2026-10-07: build frontend, testes Java selecionados e testes de interface simulada aprovados. O teste integrado confirmou persistência da grelha, conflitos de revisão, ativação e bloqueio de criação de rotas, mas não concluiu o envio ponta a ponta: o ambiente local devolveu timeouts 503/504 em diferentes serviços, incluindo identidade e clientes. Não considerar o teste integrado completo como aprovado. Os registos temporários de cada execução foram removidos.
