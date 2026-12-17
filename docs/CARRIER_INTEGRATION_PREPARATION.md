# Preparação do serviço independente de transportadoras

O `carrier-integration-service` é uma fundação isolada, **não é uma integração
GLS funcional**. Não expõe API de negócio, não publica nem consome mensagens,
não comunica com os restantes serviços e não contém cliente SOAP ou credenciais
GLS. A única rota acessível é a verificação de saúde. Não existe opção para
ativar a submissão nesta versão. Não configurar o gateway para o encaminhar.

A base de dados é exclusiva do serviço. A primeira migração cria uma tabela de
operações e impede duplicação por transportadora, tipo e envio ou referência.
São estruturas de preparação: ainda não há produtor, trabalhador, reconciliação,
tratamento de erros, envio de etiquetas ou garantia de idempotência perante a
GLS. Os estados são internos e não comprovam que houve uma operação externa.

## Desenvolvimento leve, isolado

O ficheiro `compose.carrier.dev.yaml` é autónomo e destina-se a desenvolvimento
local, não a produção. Usa apenas PostgreSQL e o novo serviço, com limites de
memória de 160 MB e 320 MB respetivamente (limites, não consumo garantido).
O volume `carrier-dev-data` é persistente e exclusivo deste projeto Compose;
as portas não são publicadas e a rede é interna. Não fornece ligação à GLS nem
aos restantes microsserviços. Pode ser necessário mais tempo para construir a
imagem do que para a executar.

Definir `CARRIER_DEV_DB_PASSWORD` no ambiente local de forma protegida, sem o
colocar no repositório, e executar a partir da pasta do projeto:

```powershell
docker compose -f compose.carrier.dev.yaml up -d --build
docker compose -f compose.carrier.dev.yaml ps
docker compose -f compose.carrier.dev.yaml logs carrier-integration-service
```

O serviço aplica Flyway à sua base ao arrancar. Para parar sem apagar dados:

```powershell
docker compose -f compose.carrier.dev.yaml stop
```

Não utilizar `down -v`: removeria a base persistente de desenvolvimento. Ao
alterar a password de um volume PostgreSQL já inicializado, a password guardada
na base não é alterada automaticamente. Este ambiente não substitui testes em
base descartável.

## Verificação isolada de arranque

Em 2026-12-16, a imagem foi construída e o serviço arrancou com o overlay
`compose.carrier.test.yaml`, num projeto Compose independente e com PostgreSQL
em `tmpfs`. O Flyway aplicou a migração V1 a uma base vazia; após reiniciar só
o serviço, validou a migração e reconheceu o esquema atualizado. Os dois
contentores ficaram saudáveis, sem portas publicadas. Uma chamada à rota de
envios não implementada foi recusada com HTTP 403. Numa transação revertida,
as restrições rejeitaram referência duplicada, operação de negócio duplicada
e estado inválido; a tabela ficou com zero registos. Os contentores foram
parados e a base temporária foi descartada. Estes testes não incluem contacto
com a GLS nem garantem idempotência perante a transportadora.

## Antes de integrar com operações reais

Confirmar com a GLS o contrato português, endpoint e ambiente de testes,
serviços, recolhas, campos e regras de reconciliação. Implementar autenticação e
permissões entre serviços, configuração segura de credenciais, validações,
outbox persistente, uma referência estável e reconciliação de resultados
incertos antes de qualquer reenvio. Tratar criação, recolha, estados e etiquetas
separadamente, com testes de duplicação e falhas em bases isoladas. A inclusão
na stack principal, gateway e produção requer configuração e validação próprias.
