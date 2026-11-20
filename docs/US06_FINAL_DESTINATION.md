# US06 — Serviços pelo destino final

- A pesquisa usa apenas país e código postal do Local de entrega. Recolha e faturação nunca preenchem esse destino implicitamente.
- A lista resulta da interseção entre serviços ativos elegíveis no catálogo e serviços com preços na tabela associada ao cliente. O catálogo também exige grupo e zona ativos, respeitando as restrições de cliente/agência existentes.
- Qualquer alteração do país/código postal de entrega limpa imediatamente o serviço, tabela apresentada e cotação. A consulta anterior é cancelada; respostas antigas não substituem a lista atual. O utilizador seleciona novamente um serviço validado para o novo destino.
- A criação pela API não confia na pesquisa feita no browser: `ShipmentService.create` pede nova cotação, `RemotePricingService` envia `recipient.country` e `recipient.postalCode`, e `ServicePrices.quote` volta a consultar o catálogo elegível.
- Serviço inativo ou incompatível produz HTTP 422 com mensagem explícita. A rejeição acontece antes de registar o destinatário, consumir o número de envio ou persistir o envio. Indisponibilidade de integrações continua a bloquear, sem aceitar o serviço por omissão.
- O botão Gravar do compositor alargado continua pendente da persistência dos campos adicionais; esta US reforça a validação da API de criação já existente, sem ativar uma gravação parcial.

## Verificação

- `scripts/us06-browser-check.mjs`: componente real com API simulada; separação entrega/recolha/faturação, inativos, mudança de país/CP, destino vazio, limpeza da cotação e resposta obsoleta.
- `FinalDestinationPricingTest`: pedido HTTP real contra servidor local de teste, verificando país/CP enviados em cada pedido e propagação de HTTP 422.
- `ServicePricesTest`: consulta da elegibilidade em cada cotação, rejeição de inativos/serviço retirado, destino transmitido ao catálogo.
- `ShipmentServiceTest`: rejeição na gravação sem persistir envio/destinatário ou consumir numeração.
- Regressões do catálogo e dos padrões de códigos postais.

Validação em 13/10/2026: 23 testes Java aprovados (7 preços, 1 contrato HTTP de destino, 6 envios, 8 catálogo e 1 códigos postais), teste do componente no navegador e build frontend aprovados. Não foi criada informação de negócio na base de trabalho. Estas verificações não equivalem a um teste ponta a ponta autenticado através do gateway.
