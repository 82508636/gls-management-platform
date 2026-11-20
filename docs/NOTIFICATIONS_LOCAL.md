# Notificações por e-mail em desenvolvimento

O perfil local usa RabbitMQ para a fila e Mailpit para capturar mensagens SMTP.
**O Mailpit não entrega e-mails reais**: não deve ser usado em produção. As caixas
de teste podem conter dados pessoais; prefira endereços e dados fictícios.

Na raiz do projeto, depois de inicializar o `.env` com `scripts\init-local-env.cmd`,
inicie o serviço de envios com o override de notificações:

```powershell
docker compose -f compose.yaml -f compose.dev.yaml -f compose.notifications.local.yaml up -d --build --wait shipment-service
```

As dependências do serviço de envios também são iniciadas. Para executar a aplicação
completa, acrescente `api-gateway` ao comando. Os primeiros arranques podem demorar
enquanto são criadas as imagens e iniciadas as bases de dados.

## Testar uma notificação

Crie um envio (ou uma recolha com envio associado), ative a opção **E-mail** e
indique um endereço de teste. Após gravar, consulte o Mailpit. A notificação é
criada apenas para novos envios com a opção selecionada; editar um envio não
envia novamente. Sem o override local a funcionalidade fica desativada.

O pedido de notificação é guardado na mesma transação do envio e publicado numa
fila durável após confirmação do RabbitMQ. Se o RabbitMQ estiver indisponível,
continua pendente na base de dados. O consumidor tenta enviar três vezes e, em
caso de falha, coloca a mensagem na fila `shipment.notification.email.dead` para
análise. A deduplicação evita reprocessamentos normais; como SMTP e base de dados
não são transacionais entre si, uma falha após aceitação SMTP e antes da gravação
pode ainda causar um e-mail duplicado. A aceitação pelo Mailpit não é entrega real.

- Caixa Mailpit: <http://localhost:8025>.
- Consola RabbitMQ: <http://localhost:15672>.
- O utilizador e password do RabbitMQ, exclusivamente para este ambiente local,
  são `ltft-local` e `ltft-local-only`. É possível defini-los no `.env` como
  `NOTIFICATIONS_RABBIT_USER` e `NOTIFICATIONS_RABBIT_PASSWORD` **antes do primeiro arranque**.
- SMTP para processos no host: `localhost:1025`; AMQP no host: `localhost:5672`.
  Dentro da rede Compose usam-se `notification-mailpit:1025` e
  `notification-rabbitmq:5672`.

As portas são acessíveis apenas no próprio computador. O RabbitMQ inicializa as
credenciais apenas num volume novo: mudar o `.env` depois não altera automaticamente
o utilizador já gravado. O volume `notification-rabbitmq-local-data` é independente
do antigo `notification-rabbitmq-data`; o antigo não é eliminado nem migrado.
O Mailpit e o RabbitMQ mantêm os seus dados em volumes mesmo quando os contentores
são parados. Não execute `down -v` se quiser preservar esses dados.

Para consultar estado e logs:

```powershell
docker compose -f compose.yaml -f compose.dev.yaml -f compose.notifications.local.yaml ps
docker compose -f compose.yaml -f compose.dev.yaml -f compose.notifications.local.yaml logs --tail 100 shipment-service notification-rabbitmq notification-mailpit
```

Para parar apenas a infraestrutura local de notificações, sem remover dados:

```powershell
docker compose -f compose.yaml -f compose.dev.yaml -f compose.notifications.local.yaml stop notification-rabbitmq notification-mailpit
```
