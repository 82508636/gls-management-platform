# US03 — Guardar preços sem ativação manual

## Regra

- Novas tabelas são guardadas com estado ACTIVE. Não existe um passo de ativação no fluxo normal.
- Tabelas antigas DRAFT também são elegíveis: não é preciso migrar ou ativar manualmente os dados existentes. Guardar uma grelha antiga atualiza o estado para ACTIVE.
- DRAFT e ACTIVE são editáveis por administradores; ARCHIVED não é editável nem utilizável. A interface apresenta «Guardada» para os dois primeiros estados.
- A elegibilidade depende da data do envio, entre validFrom e validTo, inclusive. Sem validTo não há limite final. A lista de opções recebe shipmentDate e filtra no backend; o frontend mantém o mesmo filtro como proteção adicional. O endpoint legado sem data usa o dia atual de Lisboa.
- Uma célula vazia é null, não zero. A cotação rejeita um escalão sem preço para o serviço pedido; zero explicitamente configurado é válido.
- Os valores monetários e a identificação da tabela são copiados para o envio no momento da criação. Consultar um envio não recalcula os preços a partir da tabela atual. Alterar a tabela afeta cotações futuras, não valores históricos.
- Mantêm-se as permissões, o controlo de revisão da grelha e a proteção contra gravações duplicadas.

O endpoint de ativação anterior é mantido por compatibilidade, mas não é necessário para guardar nem utilizar preços.

## Verificação

Validação final concluída em 12/10/2026: corrigido o INSERT da base H2 do teste (nove colunas e nove parâmetros). Nova execução de ServicePricesTest e PricingServiceTest concluída sem falhas. A correção é exclusiva dos testes; não altera dados comerciais nem requer novo deployment da aplicação.

- PricingServiceTest: disponibilidade sem ativação, limites de validade inclusivos, edição e bloqueio de arquivo.
- ServicePricesTest: gravação DRAFT/ACTIVE, arquivo, execução SQL da seleção por estado e validade, célula null versus zero, nova cotação sem alterar a anterior.
- ShipmentServiceTest: os valores copiados para um envio permanecem iguais após mudar a cotação do mesmo serviço.
- scripts/us03-pricing-browser-check.mjs: grelhas ACTIVE e DRAFT editáveis, gravação de null/zero, ausência de ativação e arquivo apenas de leitura; respostas de API isoladas, sem dados comerciais criados.
