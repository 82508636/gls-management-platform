# Catálogo de serviços operacionais

## Objetivo

O catálogo descreve as capacidades e regras operacionais de um serviço de transporte. É administrado em `/configuracao/servicos` e não cria uma relação pai–filho com as rotas de preços.

As rotas continuam a pertencer exclusivamente às tabelas de preços e a ser editadas de forma autónoma. As opções de cálculo guardadas num serviço são instruções para um futuro motor de cálculo, não referências a rotas.

## Modelo

- `service_groups`: catálogo administrável de grupos, com ID, designação, estado e auditoria.
- `billing_zones`: zonas pesquisáveis com código único, designação, país, grupo e padrões de código postal.
- Existem quatro zonas iniciais independentes: Portugal Continental (prefixos 1–8), Portugal Ilhas (9), Espanha Continental (01–50, exceto 07, 35 e 38) e Espanha Extramarítimo (07 Baleares, 35 e 38 Canárias, 51 Ceuta e 52 Melilha). As zonas originais vinculadas à referência utilizam o prefixo de quatro dígitos em Portugal e de dois em Espanha, desde que conste da referência e não esteja associado a regiões contraditórias; não é necessário encontrar o código completo. O reconhecimento de um prefixo não comprova que o código completo esteja atribuído nem que a transportadora o sirva. Prefixos ausentes ou ambíguos não identificam automaticamente uma zona comercial. Estas zonas não são associadas automaticamente a serviços ou tabelas de preços. Zonas personalizadas podem continuar a usar padrões; `#` representa um algarismo e não prova que o código tenha sido atribuído.
- A referência de códigos individuais de Portugal e Espanha é importada do GeoNames (`https://download.geonames.org/export/zip/`), com atribuição a GeoNames, CC BY 4.0. Não é uma lista oficial dos CTT ou Correos e pode estar incompleta ou desatualizada. O modo estrito `LTFT_POSTAL_DIRECTORY_STRICT_ENABLED` está desligado por defeito. Quando ligado, apenas os códigos presentes na tabela `postal_code_reference` são aceites para PT/ES, mesmo em zonas personalizadas; uma tabela vazia bloqueia a elegibilidade. O importador `pwsh scripts/import-postal-reference.ps1 -Target isolated` executa-se apenas em base de teste verificada; `-Target work` altera a base de trabalho, em transação, e exige esquema V15 aplicado. Importar e verificar os dois países antes de ativar o modo estrito. A importação não altera as associações de serviços e tabelas comerciais.
- A consulta informativa de prefixos suporta ainda GB, IE, NL e MT, usando as referências europeias parciais existentes. Um prefixo encontrado não confirma o código completo nem a cobertura da transportadora; um prefixo ausente ou formato não reconhecido não significa que o destino seja inválido. Não altera a elegibilidade comercial: as zonas de referência GB/NL/IE não confirmam códigos completos com os dados atuais e a referência de MT contém apenas prefixos. Antes de permitir serviços, configurar zonas comerciais fiáveis; não interpretar uma ausência como prova de que a GLS não cobre o destino.
- `operational_services`: identidade, transporte, trânsito, cálculo, horários, capacidades, definições, estado e auditoria.
- `operational_service_zones`: zonas permitidas e prazos mínimo/máximo próprios.
- `operational_service_package_limits`: limites para caixa, documento e palete.
- coleções de dias de recolha/entrega, clientes exclusivos e agências bloqueadas.

As associações de recolha ligam apenas serviços operacionais entre si. Não aceitam autorreferências e apenas podem apontar para serviços ativos.

## Regras de integridade

- código de serviço, código de zona e ID de grupo são normalizados em maiúsculas e são únicos;
- urgência limitada a `1..5`;
- mínimos nunca podem exceder os máximos;
- a hora final de recolha tem de ser posterior à inicial e ambas são indicadas em conjunto;
- `Sem recolha` não pode coexistir com horário, dias ou serviços de recolha associados;
- uma zona ou tipo de volume não pode ser repetido no mesmo serviço;
- zonas selecionadas têm de existir e estar ativas;
- clientes exclusivos têm de existir;
- a única agência reconhecida é `LTFT`; restrições antigas são consolidadas sem remover bloqueios;
- valores físicos e pesos máximos têm de ser positivos.

As edições reutilizam os registos de zona e volume já associados sempre que a chave funcional é a mesma. Isto evita conflitos de unicidade e conserva uma atualização transacional.

## Segurança

- `ADMIN`, `OPERATOR`, `ACCOUNTING` e `FRONT_DESK` podem consultar serviços, grupos e zonas;
- apenas `ADMIN` pode criar, alterar, ativar ou inativar estes catálogos;
- `HEAD` possui a mesma autorização de leitura de `GET`;
- respostas de erro apresentadas ao frontend são genéricas.

O catálogo corre no `catalog-service` (porta interna `8085`, sem publicação no host) e possui a base PostgreSQL `catalog`. Para validar
clientes exclusivos, envia o JWT do administrador para `POST /internal/v1/customers/existence` no
`customer-service`. A tabela do catálogo conserva apenas os UUIDs: não há chave estrangeira nem acesso direto à base
`customer`. Uma falha desta integração devolve `503` e impede a gravação.

## Endpoints

### Serviços

- `GET /api/operational-services`
- `GET /api/operational-services/{id}`
- `POST /api/operational-services`
- `PUT /api/operational-services/{id}`
- `PATCH /api/operational-services/{id}/status`

### Grupos

- `GET /api/service-groups`
- `POST /api/service-groups`
- `PUT /api/service-groups/{id}`
- `PATCH /api/service-groups/{id}/status`

### Zonas de faturação

- `GET /api/billing/zones`
- `POST /api/billing/zones`
- `PUT /api/billing/zones/{id}`
- `PATCH /api/billing/zones/{id}/status`

Os três endpoints de listagem aceitam `active=true|false` para filtragem por estado.

## Interface

- `/configuracao/servicos`: lista compacta, pesquisa local e filtro por estado;
- `/configuracao/servicos/create`: formulário integral dos dez blocos;
- `/configuracao/servicos/{id}/edit`: consulta e edição;
- `/configuracao/grupos-servicos`: manutenção de grupos;
- `/billing/zones`: manutenção e pesquisa de zonas de faturação.

As transportadoras apresentadas no seletor são, nesta fase, opções controladas da interface. Quando existir um catálogo próprio de transportadoras, o campo deverá passar a referenciar essa entidade sem alterar a independência das rotas.

## Migração e testes

A migração própria `services/catalog-service/.../V1__create_catalog_domain.sql` cria todas as tabelas, restrições e
índices na base `catalog`. Os testes do domínio cobrem criação válida, horários incoerentes, duplicação de zonas/tipos
de volume, zonas inativas, clientes inexistentes e indisponibilidade do serviço de Clientes. Os testes HTTP cobrem
leitura, `HEAD`, anonimato e escrita exclusiva de `ADMIN`. A bateria real confirma ainda duplicados `409`,
configurações inválidas `422`, CORS e revogação imediata do mesmo token (`200 → 401 → 200`).
