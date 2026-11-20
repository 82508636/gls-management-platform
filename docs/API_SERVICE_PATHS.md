# Caminhos por microsserviço

Os prefixos explícitos são introduzidos como aliases compatíveis. Os caminhos
anteriores continuam disponíveis durante a migração. O gateway remove o nome do
serviço antes de encaminhar, pelo que os controladores de destino continuam a
aplicar as suas regras de autorização atuais.

| Serviço | Caminhos públicos no gateway |
| --- | --- |
| customer-service | `/api/customer-service/customers/**`, `/recipients/**`, `/vat-validations/**` |
| shipment-service | `/api/shipment-service/shipments/**`, `/api/shipment-service/customers/{id}/services` |
| pickup-service | `/api/pickup-service/pickup-points/**` |
| workforce-service | `/api/workforce-service/collaborators/**`, `/reference-data/**` |
| identity-service | `/api/identity-service/admin/users/**` |
| catalog-service | `/api/catalog-service/operational-services/**`, `/service-groups/**`, `/billing/zones/**`, `/additional-fees/**`, `/suppliers/**` |
| pricing-service | `/api/pricing-service/pricing/**` |

Nas células com vários caminhos, os caminhos abreviados usam o mesmo prefixo de
serviço da primeira entrada. O endpoint de serviços do cliente pertence ao
shipment-service, não ao customer-service.

O adaptador `frontend/src/apiPaths.ts` converte os caminhos antigos dos
componentes para os novos ao enviar pedidos autenticados. Não altera destinos
externos, parâmetros nem URLs já normalizados. Trata-se de um passo de transição:
os próprios componentes podem ser migrados para chamadas explícitas mais tarde.

As chamadas internas de decisão de identidade, referência de clientes,
destinatários e cálculo de envio têm aliases sob `/internal/v1/{serviço}/...`.
Os caminhos antigos continuam disponíveis com as mesmas regras de autorização.
As leituras diretas preços → catálogo, preços → clientes, identidade →
colaboradores e envios → motoristas usam igualmente os prefixos explícitos.
Estes aliases diretos autorizam apenas os métodos necessários, com as mesmas
restrições de acesso dos caminhos anteriores.

Implantação: disponibilizar primeiro os aliases nos serviços de destino, depois
atualizar os serviços chamadores e, por último, o gateway e o frontend. Não
remover os caminhos antigos antes de validar todos os consumidores e de planear
reversão. Não expor as rotas `/internal/**` pelo gateway público.
