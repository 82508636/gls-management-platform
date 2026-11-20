# Teste isolado das notificações

O teste é opt-in e utiliza exclusivamente os três contentores efémeros de
`compose.notifications.test.yaml`: PostgreSQL na porta local 15441, RabbitMQ
na 15673 e Mailpit nas portas 11026 (SMTP) e 18026 (API). Não aponta para a
base, a fila ou a caixa de trabalho. É necessário ter estas portas livres.
Os dados do PostgreSQL e RabbitMQ ficam em memória e o Mailpit não tem volume.

Na raiz `gls-management-platform`, em PowerShell:

```powershell
docker compose -p ltft-notifications-tests -f compose.notifications.test.yaml up -d --wait
$env:JAVA_HOME = (Resolve-Path '.tools/jdk-21').Path
$env:LTFT_RUN_NOTIFICATION_IT = 'true'
.\.tools\maven\bin\mvn.cmd -pl services/shipment-service -am '-Dtest=NotificationPipelineIntegrationTest' '-Dsurefire.failIfNoSpecifiedTests=false' test
Remove-Item Env:LTFT_RUN_NOTIFICATION_IT
docker compose -p ltft-notifications-tests -f compose.notifications.test.yaml down
```

O teste verifica publicação do outbox, entrega na caixa isolada, repetição do
evento, falha SMTP com encaminhamento para a fila de erros e reprocessamento
após recuperação. A simulação de falha SMTP usa uma porta local sem servidor;
se essa porta estiver ocupada, o resultado não será fiável. O teste não cobre
perda do RabbitMQ, envio real de e-mail ou entrega exatamente uma vez em caso
de interrupção entre aceitação SMTP e confirmação na base de dados.

O comando `down` remove apenas os contentores e a rede do projeto de testes
acima, perdendo o seu conteúdo efémero. Não executa `down` no projeto normal.
