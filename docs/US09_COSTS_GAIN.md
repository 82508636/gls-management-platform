# US09 — Custos e ganho (regra provisória)

Por decisão do utilizador, os custos são explicitamente fixados em 0 €, sem apuramento de despesas ou preços de compra nesta fase.

- Ganho = venda antes de todas as taxas e IVA − custos.
- No formulário, esta venda é o subtotal calculado pelo US08.
- Na consulta, usa-se o preço de transporte guardado (`basePrice`), incluindo adicionais de peso. Evita incluir combustível em envios antigos cujo `subtotal` tinha outra semântica.
- A API devolve `totalCosts: 0`, `gain` e `costsStatus: TEMPORARY_ZERO`. Não altera os valores históricos guardados.
- Frontend apresenta venda, custos e ganho separadamente, com indicação da regra provisória. Sem cálculo válido, o ganho não é inventado.
- As despesas podem continuar registadas, mas não são descontadas enquanto vigorar esta regra.
- Mantêm-se as permissões existentes de consulta de envios: ADMIN, OPERATOR, ACCOUNTING e FRONT_DESK. CUSTOMER, DRIVER e anónimos não têm acesso à lista/API.
- O apuramento real de custos e despesas fica adiado, não concluído.

Validação: 9 testes de serviço/serialização e 4 de permissões passaram; build TypeScript/Vite e teste de navegador passaram. O script de integração US08 inclui agora custos/ganho e coerência entre criação e consulta.

Integração real validada: login, criação no formulário, resposta da API, listagem e diálogo de consulta apresentam custos 0 € e ganho 2,06 € para subtotal 2,06 € / total 2,71 €. Dados temporários removidos. Serviço de envios atualizado e saudável.
