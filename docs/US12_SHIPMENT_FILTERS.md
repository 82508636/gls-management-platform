# US12 — Pesquisa e filtros de envios

A pesquisa e todos os filtros são executados no backend antes da paginação. A lista apresenta 25 resultados por página; as contagens são calculadas sobre o conjunto filtrado.

- Pesquisa: número do envio, referências, cliente, destinatário, código postal e serviço (código/designação). Caracteres `%`, `_` e `!` são pesquisados literalmente.
- Filtros: estado, pagamento, datas, serviço, cliente, país e código postal de destino, utilizador criador, volumes, peso e ocultação de finalizados.
- Intervalos invertidos são rejeitados no frontend e no backend.
- Aplicar ou limpar filtros regressa à primeira página. Atualizar mantém os filtros.
- Uma página que deixou de existir regressa à última página válida, sem remover os filtros.
- Criar ou editar um envio desencadeia nova consulta da lista. A edição mantém os filtros; a criação limpa-os para apresentar o novo envio.
- Uma falha de carregamento conserva os últimos dados e apresenta uma indicação de que não foram atualizados.

## Verificação

`node scripts/us08-integration-check.mjs --filters` executa os testes de criação/edição e os cenários US12 com 52 envios temporários isolados, removidos no final. Inclui correspondências fora da primeira página, todos os filtros, contagens, caracteres literais, limpeza e ajuste de uma página que ficou vazia.

O teste unitário `clampsAnEmptyPageUsingTheFilteredCount` verifica que a correção da página reutiliza os mesmos filtros.

Validação concluída em 23/10/2026: integração real com 52 envios e limpeza dos dados temporários; 13 testes de serviço e 5 de segurança sem falhas; compilação do frontend e regressão do formulário aprovadas. Serviço atualizado e saudável.
