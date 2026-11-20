# US05 — Preços personalizados por cliente

## Utilização

Clientes → Editar → Tabela de preços → Personalizar preços deste cliente.
É necessário ter uma tabela associada e perfil ADMIN. Abrir o editor não grava nada.
Os grupos abrem em acordeão e apresentam os valores existentes; cada grupo tem o seu botão Gravar tabela.

## Regras

- Na primeira gravação, uma transação copia a tabela associada, incluindo validade, moeda, combustível, IVA e todos os grupos de preços por serviço. Guarda a alteração e associa a cópia ao cliente.
- A cópia tem um ID/código próprios, `source_plan_id` e `owner_customer_id`. A tabela original e os outros clientes não são modificados.
- Nas gravações seguintes, edita-se a mesma tabela personalizada. A cópia não acompanha alterações posteriores na tabela de origem.
- Valores não editados, preços zero, células null, escalões e adicionais mantêm-se. As antigas rotas de preços não são usadas nem copiadas: o cálculo atual utiliza grupos de serviços.
- A revisão da associação e a revisão do grupo impedem gravações desatualizadas. Uma falha anula a cópia, os preços, a associação e a auditoria na mesma transação.
- Uma tabela exclusiva de um cliente não pode ser atribuída a outro (verificação na aplicação e trigger na base de dados).
- A validade e a elegibilidade por destino continuam a aplicar-se pela US04; envios anteriores mantêm os seus valores registados.

## Auditoria

`customer_price_audit` guarda o grupo, utilizador autenticado, data/hora e JSON anterior/novo em cada gravação dos grupos personalizados, incluindo gravações pela página geral de tabelas. A criação da cópia regista os valores herdados. Na ficha, Consultar histórico de preços mostra as 100 entradas mais recentes, com ID do utilizador, data/hora e grupo.

## Contratos e testes

- `PUT /api/pricing/customers/{id}/custom-prices/{groupId}`: `{planId, assignmentRevision, grid}`; ADMIN.
- `GET /api/pricing/customers/{id}/price-history`.
- `CustomerPriceCustomizationTest`: PostgreSQL real em schemas temporários isolados, removidos no fim; cópia, isolamento, valores preservados, revisão, rollback e auditoria.
- `CustomerPriceCustomizationSecurityTest`: autenticação, ADMIN, autor obtido do JWT, validação de peso.
- `scripts/us05-browser-check.mjs`: editor React com API simulada; cópia apenas ao guardar, conservação das células, gravações seguintes na cópia e histórico.

Validação de 13/10/2026: 19 testes Java aprovados (6 da US05 e 13 de regressão da associação/cálculo), incluindo 3 testes PostgreSQL sem saltos. Build frontend e teste do editor no browser aprovados. O teste do browser usa respostas simuladas; os testes PostgreSQL usam o serviço real de personalização e persistência, com catálogo/cliente isolados. Não se afirma aqui uma validação ponta a ponta através do gateway.
