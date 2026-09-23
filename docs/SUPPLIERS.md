# Fornecedores — dados gerais

## Âmbito

Página `/entidades/fornecedores`, persistida no `catalog-service` e na sua base
PostgreSQL. Não se cria um microserviço/base de dados adicional para este catálogo.
Migration aditiva `V3__suppliers.sql`; não importa nem elimina dados existentes.

- Listagem pesquisável por código, designação curta/social e NIF; criação, consulta,
  edição e desativação. Sem eliminação destrutiva na API.
- Código numérico sequencial atribuído no servidor, não editável (pode ter intervalos).
- Categorias geríveis, com designação única sem distinguir maiúsculas, estado e auditoria.
  Migration V4 acrescenta as 20 categorias distintas indicadas pelo utilizador, sem
  substituir entradas existentes; “Outros” é inserido uma única vez. Cores editáveis
  em hexadecimal, tabela pesquisável, ordenação e paginação 10/25/50. Desativação e
  reativação preservam referências e histórico; não existe eliminação definitiva.
  Categorias inativas não podem ser selecionadas em novos registos, mas podem manter-se
  nos fornecedores já associados.
- Empresa é uma designação obrigatória introduzida pelo administrador; ainda não existe
  neste módulo um catálogo de empresas nem isolamento multiempresa.
- Dados fiscais, contactos, expedição, condições de pagamento, IBAN/SWIFT, idioma,
  observações, indicadores de transportador/transitário e agências Fafe/Taipas.
- Agência de faturação obrigatoriamente incluída nas agências autorizadas.
- NIF opcional, normalizado (espaços/prefixo de país), único por país quando preenchido;
  dígito de controlo português validado. Outros países: formato alfanumérico.
- IBAN opcional: normalização e checksum mod97; comprimento português validado.
  SWIFT opcional: formato 8/11 caracteres. Não confirma titularidade bancária.
- Validação VIES explícita reutiliza `/api/vat-validations`, preenchendo nome/morada
  fiscal quando disponíveis. Não sobrescreve campos se o formulário mudar durante a
  consulta. Não condiciona gravação à disponibilidade de um fornecedor externo.
- Auditoria criada/alterada por/em e versão otimista: edição desatualizada recebe 409.

## Acesso e endpoints

`GET/HEAD /api/suppliers`, `GET /api/suppliers/{id}` e
`GET/HEAD /api/suppliers/categories`: ADMIN ou ACCOUNTING.

`POST /api/suppliers`, `PUT /api/suppliers/{id}`,
`POST /api/suppliers/categories`, `PUT /api/suppliers/categories/{id}`: apenas ADMIN.

O Gateway encaminha para o Catálogo; os controlos OIDC/JML continuam ativos.
Não são caminhos do cache de referências. Dados bancários não são expostos aos
perfis operacionais. Erros usam o tratamento central, sem devolver o conteúdo enviado.

## Fora deste incremento

Conta corrente, moradas/filiais adicionais, certificados, documentação e integração
com software de faturação estão explicitamente pendentes. Não há lançamentos,
transferências bancárias nem alterações automáticas ao cálculo dos envios.
As escolhas fixas GLS Taipas/GLS Fafe nas taxas adicionais mantêm o contrato atual;
a ligação destas regras e do campo transportadora dos serviços ao novo catálogo
exige uma migração explícita posterior, sem converter IDs silenciosamente.

## Validação

Frontend: `cd frontend; npm run build`.

Testes Java selecionados: `SupplierServiceTest`, `SupplierSecurityTest`, mais regressão
`AdditionalFeeServiceTest` e `AdditionalFeeSecurityTest`: 18 testes aprovados em 23/09/2026.

E2E local: `node scripts/suppliers-e2e.mjs` (requer stack atualizada, frontend, Chrome e
Playwright em `work/e2e-runtime`). Cria um utilizador ADMIN temporário, categoria e
fornecedor com identificadores aleatórios; limpa exclusivamente esses registos no fim.
Exercita browser/OIDC, criar/recarregar/editar, auditoria, conflitos e validações,
e produz capturas desktop/mobile em `work/runtime`. Não usa contas/dados reais.

Runtime/E2E aprovado em 23/09/2026; migration V3 aplicada e Catálogo/Gateway saudáveis.
Foram confirmados criar categoria/fornecedor, recarregar, editar/desativar,
auditoria, versão desatualizada 409, agência/IBAN inválidos 422 e layout desktop/mobile.
Os dados temporários foram removidos. A consulta ao VIES externo não foi exercitada
neste E2E; o formulário reutiliza a integração existente.

Uma execução anterior recebeu 504 no Gateway, com conclusão tardia no Catálogo;
a repetição integral passou sem aumentar timeouts. A estabilidade/latência global
continua sendo um ponto separado, não dado como resolvido por este incremento.
Em caso de timeout na gravação, confirmar a lista antes de repetir a operação.
