# US08 — Cálculo automático de preços e gravação

## Regras implementadas

- A tabela associada ao cliente e o serviço elegível para o destino final determinam o preço.
- É usado o primeiro escalão que cobre o peso faturável: 6 kg usa o escalão até 10 kg, não o de 5 kg.
- Adicionais por quantidade são cobrados por blocos completos, arredondados por excesso.
- Subtotal é o transporte, incluindo adicionais de peso, antes de taxas e IVA.
- Uma única taxa externa pode estar associada à tabela, com início/fim de validade inclusivos. Se estiver ativa, dentro da validade e cumprir as condições configuradas, aplica-se automaticamente.
- O antigo combustível configurado diretamente na tabela não é usado. Não há conversão automática de percentagens antigas em novas taxas.
- Percentagens da taxa incidem sobre o transporte antes de taxas e IVA. O IVA segue a configuração do serviço/taxa; valores com a mesma taxa de IVA são agrupados antes do arredondamento monetário.
- Total = subtotal + taxa adicional aplicável + IVA.
- Preço vazio não é zero. Regras ambíguas, preço em falta ou dados necessários em falta bloqueiam o cálculo com mensagem.
- Associação de taxa é auditada com utilizador/data e copiada ao personalizar uma tabela para um cliente.

## Frontend

Configurar a taxa em Taxas adicionais e associá-la no painel «Taxa adicional automática» da tabela de preços. Não é necessário ativá-la no envio.

O formulário recalcula quando mudam cliente, serviço, destino, data, peso, volumes, mercadoria, fornecedor, cobrança, retorno ou quantidade exigida pela taxa. Falhas limpam os totais e impedem gravar.

«Gravar» envia uma expectativa de tabela, versão, subtotal, IVA, total e moeda. O backend recalcula antes de criar destinatário/envio; divergências obrigam a rever o novo cálculo. Valores guardados são sempre os calculados no backend. Envios antigos não são recalculados.

Os campos complementares do formulário são conservados num snapshot JSON limitado a 64 KiB e podem ser consultados nos detalhes do envio. A data de entrega fica neste snapshot: não é confundida com o vencimento financeiro. Não são executadas notificações, impressão, faturação ou integração com transportadoras; as preferências/despesas ficam registadas, sem lançamento contabilístico. O US09 introduziu posteriormente custos provisórios explícitos de 0 € e ganho igual à venda antes de taxas, por decisão do utilizador; ver US09_COSTS_GAIN.md.

## Verificações

- 58 testes de backend na primeira bateria completa, sem falhas.
- 4 testes PostgreSQL de personalização/associação/auditoria, em schema isolado removido no fim.
- Nova bateria shipment: 9 testes de serviço, 1 destino final e 1 preços/peso remoto, sem falhas. Inclui divergência entre pré-visualização/gravação sem efeitos laterais e conservação do snapshot.
- `node scripts/us08-browser-check.mjs`: componente real com API simulada; cálculo, alterações relevantes, preço em falta, bloqueio de gravação e payload de gravação.
- `node scripts/us07-browser-check.mjs`: regressão de peso e elegibilidade do destino.
- `npm run build`: TypeScript e bundle de produção.

- 4 testes do gateway: preservação de mensagens públicas de cálculo e ocultação de detalhes internos.
- `node scripts/us08-integration-check.mjs`: SSO real, cliente/tabela/taxa temporários, criação no formulário real, confirmação do snapshot na base de dados e rejeição de preço desatualizado. Subtotal 2,06 €, taxa 0,14 €, IVA 0,51 €, total 2,71 €. Fixtures removidas por identificadores exatos no final.
- Migrações pricing V7 e shipment V6/V7 aplicadas com sucesso. Serviços saudáveis, frontend e gateway respondem HTTP 200.
