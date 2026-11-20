# US11 — Consulta e edição de envios

## Regras

- A consulta individual lê `GET /api/shipments/{id}`; não depende da cópia anteriormente carregada na lista.
- ADMIN, OPERATOR e FRONT_DESK podem editar. ACCOUNTING pode consultar, incluindo o histórico. CUSTOMER e DRIVER não acedem a estes dados.
- Só se editam envios CREATED com pagamento PENDING. A referência, identificador, autor/data de criação e estado não são editáveis neste fluxo.
- Edição completa: o mesmo formulário da criação carrega o snapshot guardado. Ao guardar, são validados novamente cliente, tabela associada, destino final, serviço, mercadoria/peso, taxa e preço previsto. A configuração comercial atual é aplicada e o utilizador vê o cálculo antes de confirmar.
- Edição de notas/motorista/viatura: preserva integralmente preço e restantes dados, sem depender da configuração comercial atual. Não envia notificações nem altera custos.
- Envios anteriores à migração V8 com formulário estruturado v2 podem abrir a edição completa a partir dos dados guardados. A cobrança e a quantidade manual da taxa, não persistidas nessa versão, começam vazias e permanecem editáveis nos campos normais. Por pedido do utilizador, não há aviso amarelo nem checkbox adicional de confirmação. O servidor volta a validar o novo cálculo; o primeiro save passa a guardar o pedido completo. Envios sem formulário estruturado continuam com edição restrita de notas/motorista/viatura.

## Concorrência e histórico

- PUT `/api/shipments/{id}` recebe `{revision, shipment}`; PUT `/api/shipments/{id}/notes` recebe a revisão e apenas os quatro campos permitidos.
- A revisão é obrigatória. `@Version` protege também duas transações simultâneas, não apenas versões já desatualizadas no início do pedido.
- Um conflito devolve 409. A interface conserva os dados introduzidos mas impede a repetição automática por cima de uma versão desconhecida; é necessário reabrir o envio.
- Cada alteração efetiva grava, na mesma transação, os snapshots antes/depois, revisão, utilizador autenticado e instante UTC em `shipment_history`.
- GET `/api/shipments/{id}/history` apresenta versões anteriores. Alterações da tabela não reescrevem esses snapshots.
- As escritas continuam a usar Idempotency-Key e o mecanismo de recuperação de operações.
- A migração é aditiva; não modifica os preços existentes.

## Verificação

- `ShipmentServiceTest`: versões desatualizadas, estados fechados/pagos, preservação de preços/identidade nas notas e atribuição do histórico.
- `ShipmentSecurityTest`: leitura, edição, histórico, perfis recusados e revisão obrigatória.
- `scripts/us08-browser-check.mjs`: regressão do formulário e resultados de gravação não confirmados.
- `scripts/us08-integration-check.mjs`: SSO real, criação, consulta, reposição do formulário, recálculo, histórico, revisão antiga, duas alterações concorrentes e bloqueio em trânsito. Usa fixtures próprias, eliminadas no final.
- A opção `--legacy` simula um envio v2 anterior à migração e verifica que a gravação não exige a antiga checkbox de confirmação.

## Resultado da validação — 23/10/2026

- Teste integrado completo aprovado: edição com recálculo, histórico antes/depois e uma única gravação vencedora entre duas alterações simultâneas.
- Build do frontend e regressão do formulário aprovados.
- Testes Java: 12 do serviço, 5 de segurança, 6 de validação do formulário e 4 de normalização de erros, sem falhas.
- `scripts/us11-replay-check.mjs` aprovado: repetição exata recupera o resultado; corpo diferente com a mesma chave continua a ser rejeitado.
- O 409 observado anteriormente era um defeito do teste: o Playwright não disponibilizava `postData` de um upload feito por `fetch(Request)`, e o teste reenviava um corpo nulo. A captura passou a ler um clone do Request no navegador, sem consumir o pedido original. Não foi necessário enfraquecer a idempotência.
- Serviços em execução e saudáveis. As respostas temporárias do ledger seguem a retenção existente; fixtures de negócio e utilizadores dos testes são removidos.
