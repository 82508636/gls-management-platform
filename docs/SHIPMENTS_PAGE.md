# Envios e Serviços

Página `/envios`, acessível pelo menu principal. Lista os registos reais de shipment-service, com paginação de 25 linhas, pesquisa no servidor, filtro de estado e consulta de detalhe.

- Consulta: ADMIN, OPERATOR, ACCOUNTING e FRONT_DESK, respeitando as permissões existentes.
- Pesquisa: número local, referência externa, código/nome do cliente, destinatário, código postal e rota. A pesquisa aplica-se a todos os registos, não apenas à página corrente. Caracteres de wildcard são tratados literalmente.
- Estados atuais: Criado, Em trânsito, Entregue e Cancelado.
- Não há tracking GLS: as referências existentes são locais.
- Data de envio e vencimento não são datas de recolha/entrega; não são mostradas como tal.
- Novo envio: escolha de cliente ativo, tabela ativa válida na data do envio e rota, destinatário e remessa. O preço é calculado pelo servidor. Não existe emissão de etiquetas nem comunicação à GLS.
- Recolhas: pedidos independentes, não pontos Pickup. Criação, edição, agendamento, marcação como recolhida e cancelamento. Concluir uma recolha não gera automaticamente um envio.
- Escrita: ADMIN, OPERATOR e FRONT_DESK. ACCOUNTING apenas consulta. Não foram alteradas as permissões de administração de preços: o novo endpoint de opções devolve apenas tabelas/rotas ativas e metadados necessários à criação.
- Pedidos de recolha usam versão para evitar sobrescritas concorrentes; pedidos finalizados não podem ser reabertos ou editados.
- Filtros adicionais: data de envio, rota, cliente, país/CP destino, pagamento, volumes, peso, criador e ocultar finalizados. Filtros de fornecedor/motorista/viatura/faturação não são apresentados porque os vínculos ainda não existem.
- Migração aditiva V3 de shipment-service cria collection_requests e a sequência de referências REC. Cópia prévia local em work/runtime/before-collections-20261006.dump; contém dados privados e não deve ser versionada.

Validação: `npm run build --prefix frontend`, testes Maven de shipment-service/pricing-service e `node scripts/shipments-e2e.mjs`. O E2E usa um marcador aleatório para cliente, tabela de preços, destinatário, envio e recolha, removendo apenas os seus próprios registos no final. As sequências não são repostas e a auditoria é preservada.
