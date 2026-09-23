# Taxas adicionais — configuração comercial

Página: `/configuracao/taxas-adicionais`. O módulo pertence ao **catalog-service**,
na base de dados de Catálogo; não cria dependências de dados no serviço de Preços.
A migration `V2__additional_fees.sql` acrescenta a tabela sem alterar os registos existentes.

## Disponível

- Listagem de taxas gerais e combustível, pesquisa, filtro por tipo e ordenação.
- Criar, consultar e editar; ativar/inativar no formulário, sem eliminação de histórico.
- Código único, normalizado para maiúsculas, designações interna/cliente, tipo, IVA e ordem.
- Regras com serviços operacionais e zonas de faturação existentes e ativas.
- Fornecedores de faturação limitados a `GLS_TAIPAS` e `GLS_FAFE`.
- Cada seletor de serviço/fornecedor/zona aceita **Todos**, representado por `null`.
  Não é uma expansão dos registos atuais: a regra geral também abrange futuros registos.
- Preço e desconto em EUR ou percentagem; cálculo por quantidade inserida, expedição,
  volume, kg, m³ ou valor de cobrança; multiplicador, base, mínimo, máximo e IVA por linha.
- Condições numéricas, país ISO ou zona de destino; combinação E/OU explícita.
  Sem condições significa configuração de ativação manual.
- Designação curta, referência opcional de artigo, menus de envios/recolhas/cliente
  (checkbox ou quantidade), texto de ajuda e opção de preço específico por cliente.
- Auditoria criado/alterado por/em e concorrência otimista através de `version`.

## API e permissões

| Método | Endpoint | Permissão |
|---|---|---|
| GET / HEAD | `/api/additional-fees` | ADMIN, OPERATOR, ACCOUNTING, FRONT_DESK |
| GET / HEAD | `/api/additional-fees/{id}` | Mesmos perfis de leitura |
| POST | `/api/additional-fees` | ADMIN |
| PUT | `/api/additional-fees/{id}` | ADMIN; versão atual obrigatória |

O Gateway encaminha os pedidos para o Catálogo. Não há cache destas configurações
financeiras. A resposta contém `id`, `configuration`, `version` e os campos de auditoria.
No PUT, enviar `configuration` com `version` ao nível superior do pedido.
Validações: campos/tamanhos/enumerações, valores não negativos, `every > 0`,
desconto percentual ≤ 100, mínimo ≤ máximo, referências ativas, combinações
serviço/fornecedor/zona não repetidas, condições coerentes e menus não duplicados.
Código repetido ou edição concorrente devolvem 409; configuração inválida 400/422.

## Limites desta entrega

Esta entrega **guarda configurações, não cobra valores automaticamente**. O motor
de aplicação a envios/recolhas, os preços individuais de clientes e a ligação a
artigos de faturação ainda não são executados. A referência do artigo é texto
opcional porque ainda não existe um catálogo de artigos integrado.

Regras gerais e específicas podem coexistir. A precedência entre elas, base de
percentagens, arredondamento, escalões de quantidade e combinação entre taxas
devem ser definidos/testados no futuro motor; não são presumidos ao gravar.
As taxas de combustível usam o tipo FUEL, sem inventar períodos ou indexantes.
Não são importadas as taxas exemplificativas das imagens.

## Validação

Build frontend: `npm.cmd run build` na pasta frontend.
Testes Java: `AdditionalFeeServiceTest` e `AdditionalFeeSecurityTest` (9 testes).
E2E local: `node scripts/additional-fees-e2e.mjs`, com plataforma e frontend ligados,
Chrome e Playwright no runtime local `work/e2e-runtime`.
O teste cria um administrador temporário e uma taxa identificada aleatoriamente;
remove apenas essa taxa e esse utilizador no final. Preserva os restantes dados.
As capturas de verificação ficam em `work/runtime/fees-*.png`, fora do Git.
