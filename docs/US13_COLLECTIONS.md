# US13 — Recolhas fora da zona de ação

## Fluxo acordado

Em Envios e Serviços → Recolhas → Nova recolha abre o mesmo formulário utilizado para criar envios. Inclui expedição, recolha, entrega, mercadoria, despesas e preços. Motorista, viatura e transportador são opcionais. A morada de recolha e o telefone são obrigatórios; não existe a opção de entrega em armazém neste fluxo.

Guardar cria uma recolha e um envio numa única transação da base de dados de envios. A recolha conserva uma chave estrangeira única para o envio. A operação usa a proteção persistente de idempotência existente e o frontend impede gravações simultâneas ou repetição quando o resultado é incerto.

A origem pode estar fora da zona de ação: não é submetida às zonas de faturação do serviço. A elegibilidade e o preço do **envio associado** continuam a depender do destino final e da tabela do cliente.

## Estados e manutenção

Pendente → Agendada → Em recolha → Recolhida. Cancelada é possível em qualquer estado não finalizado. Recolhida e Cancelada são terminais. Cancelar o pedido não cancela automaticamente o envio associado.

A consulta apresenta os dados guardados e a referência do envio. A edição reutiliza o formulário completo, valida novamente o envio e sincroniza os dados da recolha, com controlo de versão. Alterações ao envio também sincronizam a recolha. O histórico do envio regista as alterações dos dados; o pedido regista utilizador/data de criação e última atualização.

Pesquisa e filtros são executados no backend, incluindo referência da recolha, envio, cliente, contacto, morada e código postal. Contagens e paginação correspondem aos filtros.

## Custos e compatibilidade

Não há cálculo nem tabela de custos de recolha nesta fase. O custo não configurado da recolha nunca é somado ao envio. Despesas e preços mostrados no formulário referem-se ao envio, mantendo a regra atual de custos de envio fixados em zero.

Pedidos antigos sem envio são preservados e identificados na consulta; não são convertidos automaticamente. Novos pedidos só podem ser criados com o envio associado.

## Testes

`node scripts/us08-integration-check.mjs --collections` verifica criação pelo formulário real, origem ES e destino PT, ligação, repetição idempotente, ausência de envio em pedido inválido, custos separados, consulta, pesquisa, edição sincronizada, versões e estados. Os dados temporários pertencem a um cliente isolado e são removidos no final.

Validação concluída em 26/10/2026: teste integrado aprovado, incluindo regressão da criação/edição de envios e cálculo de preços; 25 testes de backend aprovados (serviço, segurança, ligação e validação de recolhas); compilação do frontend e teste de regressão do formulário aprovados. Migração V9 aplicada e aplicação local ativa.
