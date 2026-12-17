# LTFT Comand Center

Plataforma web de gestão comercial e financeira de envios GLS. A GLS continua a ser o *source of truth* logístico; esta aplicação mantém a visão comercial e financeira.

> A migração incremental para microserviços está documentada em
> [`docs/MICROSERVICES.md`](docs/MICROSERVICES.md). Pickup, Clientes, Workforce,
> Identidade, Catálogo, Preços e Envios são serviços autónomos, cada um com a sua base de dados. O acesso do frontend
> converge no API Gateway documentado em [`docs/API_GATEWAY.md`](docs/API_GATEWAY.md).

## Estrutura

- `services/`: microserviços extraídos, cada um com processo e base próprios
- `services/api-gateway`: entrada HTTP única, autenticação inicial e políticas transversais da API
- `frontend/`: React + TypeScript + Vite
- `pom.xml`: parent Maven comum e reactor dos módulos ativos
- `compose.yaml`: topologia comum, sem portas nem persistência específicas de um ambiente
- `compose.dev.yaml`: desenvolvimento local, com Gateway/Keycloak no loopback e volumes persistentes
- `compose.test.yaml`: testes integrados isolados, com PostgreSQL efémero em `tmpfs`

## Pré-requisitos

- Java 21
- Maven 3.9+
- Node.js 22+
- Docker com Docker Compose

## Arranque local

1. Na primeira execução, criar o `.env` local com segredos aleatórios: `scripts\init-local-env.cmd`.
2. Iniciar as bases, Keycloak e serviços extraídos: `scripts\compose-dev.cmd up --detach --build --wait api-gateway`.
3. Iniciar o frontend: `cd frontend && npm install && npm run dev`.

O comando `scripts\start-local.cmd` é a forma mais simples de iniciar os serviços e o frontend em conjunto.
O perfil de desenvolvimento conserva os dados entre reinícios. Para parar sem apagar os volumes, execute
`scripts\compose-dev.cmd down`.

Para ativar a fila RabbitMQ e capturar e-mails de teste no Mailpit, consulte
[notificações locais](docs/NOTIFICATIONS_LOCAL.md). O Mailpit não envia e-mails reais.

Para a preparação manual de imagens destinadas à Hetzner e os passos ainda em
falta antes de instalar em produção, consulte [preparação para a cloud](docs/CLOUD_HETZNER.md).

### Consumo local de recursos

O Identity só fica saudável depois de validar um token da conta técnica JML e
inicializar a leitura de estado de acesso. Credenciais técnicas incorretas impedem
o arranque; verifique a configuração em vez de desativar a validação. O Keycloak
dev/test anuncia sempre `http://localhost:8180` como hostname público, coerente
com o issuer dos serviços, mesmo quando o token é obtido pela rede Docker.
Não foram introduzidos caches de autorização: a revogação continua a ser verificada
em cada decisão. Teste do primeiro login: `node scripts/ltft-agency-e2e.mjs --cold-login-only`
(executar depois de reiniciar as JVM, antes de usar o frontend).

O perfil de desenvolvimento aplica limites a todos os contentores para evitar que a topologia ocupe o computador
inteiro. Por omissão, os microserviços têm limite de `0.50` CPU e `448 MB`, com exceções:
Catalog e Workforce permitem `2.00` CPUs para não estrangular as primeiras operações autenticadas;
Identity permite `1.00` CPU e Customer tem `512 MB`. Cada PostgreSQL permite `0.20` CPU e `192 MB`,
o API Gateway `1.00` CPU e `448 MB`, o Keycloak `1.00` CPU e `768 MB`, e o Redis `0.10` CPU e `96 MB`. PostgreSQL
usa buffers e ligações adequados a desenvolvimento, e as JVM têm heap, metaspace, memória direta e stack limitados.

Os valores podem ser ajustados em `.env` através das variáveis `DEV_SERVICE_*`, `DEV_POSTGRES_*`, `DEV_GATEWAY_*`,
`DEV_CATALOG_CPUS`, `DEV_WORKFORCE_CPUS`, `DEV_IDENTITY_CPUS`, `DEV_CUSTOMER_*`,
`DEV_KEYCLOAK_*` e `DEV_REDIS_*` documentadas em `.env.example`. CPU é um teto, não uma reserva:
serviços ociosos não consomem automaticamente esse valor. Depois de alterar limites, recrie os contentores:

```powershell
.\scripts\compose-dev.cmd up --detach --force-recreate
```

Se um contentor terminar por falta de memória, confirme o motivo antes de aumentar apenas o respetivo limite:

```powershell
docker inspect $(.\scripts\compose-dev.cmd ps --quiet <serviço>) --format '{{.State.OOMKilled}}'
```

Por omissão, o host expõe o API Gateway em `127.0.0.1:8090` e o Keycloak em `127.0.0.1:8180`; não aceita ligações
da rede local. Os microserviços (`8081` a `8087`), PostgreSQL e Redis ficam acessíveis apenas na rede interna do
Compose. O frontend fica em `http://localhost:5173` e usa exclusivamente `VITE_GATEWAY_API_URL`, cujo valor local é
`http://localhost:8090/api`.

### Métricas e histórico (opcional)

Os oito serviços disponibilizam métricas internas. Para recolher histórico com Prometheus,
sem reconstruir a aplicação: `scripts\compose-dev.cmd --profile observability up -d --wait prometheus`.
Abrir [Prometheus](http://localhost:9091) e consultar `up{job="ltft-services"}` ou
`jvm_memory_used_bytes{job="ltft-services"}`. A porta 9091 é exclusiva do loopback.
O coletor não é uma dependência da aplicação e pode ser parado com
`scripts\compose-dev.cmd stop prometheus`, preservando o histórico.
Configuração, limites, queries e validação: [observabilidade](docs/OBSERVABILITY.md).

Para abrir dashboards pré-configurados no [Grafana](http://localhost:3000):

```powershell
node scripts/init-grafana-secrets.mjs
.\scripts\compose-dev.cmd --profile observability up -d --wait prometheus grafana
```

Utilizador local `ltft-admin`; password no ficheiro ignorado `.secrets/grafana-admin-password`
(não a colocar no Git ou em logs). O inicializador preserva credenciais existentes.
Grafana expõe apenas `127.0.0.1:3000` e guarda os seus dados no volume `grafana-data`.
Fonte Prometheus e dashboard inicial são provisionados automaticamente a partir de `infra/grafana`.

O Compose aguarda pelos `healthchecks` do PostgreSQL, Keycloak e serviços dos quais outros componentes dependem.
Um serviço Spring só fica saudável depois de aplicar as migrations Flyway e validar o esquema JPA. Para confirmar o
ambiente, execute `.\scripts\compose-dev.cmd ps` e verifique `http://localhost:8090/readyz`. Para diagnóstico
interno use `.\scripts\compose-dev.cmd logs <serviço>`; não publique temporariamente a porta do microserviço.

As passwords das bases, a password administrativa do Keycloak e o segredo do cliente JML são obrigatórios e não têm
valores predefinidos no código ou no Compose. O `.env` é ignorado pelo Git e o inicializador não apresenta os valores
gerados. Se já existirem contentores, o inicializador recupera os seus valores sem os mostrar. Se existir apenas um
volume PostgreSQL, inicia-o temporariamente e roda a password sem apagar os dados; volumes Keycloak sem qualquer
contentor de referência continuam a exigir intervenção manual. Quando existe o contentor Keycloak mas já não existe
o `identity-service` do qual recuperar o segredo JML, o inicializador preserva o realm e os utilizadores e roda apenas
esse segredo através da API administrativa. Se a password administrativa gravada no contentor já não for válida,
o inicializador usa o mecanismo oficial de recuperação do Keycloak para criar uma conta temporária, redefine a conta
administrativa permanente e remove a conta temporária antes de terminar. O realm usa um placeholder de ambiente para
importar o segredo JML, mantendo-o fora do JSON versionado.

Se um volume PostgreSQL existente tiver uma password interna diferente da registada no `.env`, execute
`scripts\init-local-env.cmd -Repair`. O modo de reparação redefine os utilizadores PostgreSQL para os valores do
`.env`, sem apagar schemas, migrations ou dados.

O gateway valida a presença, assinatura e decisão JML atual do JWT antes do encaminhamento, limita pedidos e cabeçalhos, aplica timeouts,
CORS e cabeçalhos seguros, e propaga um `X-Correlation-ID`. Os microserviços continuam a validar o token, a revogação
JML e as roles: o gateway não substitui a autorização do dono de cada domínio. O rate limiting usa Redis e uma chave
por identidade autenticada. A cache limita-se a catálogos de referência, é invalidada nas escritas e só é consultada
depois de o gateway confirmar a decisão JML atual.

O realm local `ltft` é importado automaticamente com o cliente público `ltft-web` e os perfis `ADMIN`, `OPERATOR`, `ACCOUNTING`, `CUSTOMER`, `DRIVER` e `FRONT_DESK`. As credenciais administrativas locais vêm exclusivamente de `.env`.

O frontend autentica através de OIDC Authorization Code com PKCE. Ao abrir `http://localhost:5173`, a aplicação tenta recuperar silenciosamente uma sessão SSO existente (`prompt=none`); sem sessão, apresenta o botão `Login` sem entrar num ciclo de redirects. A password é introduzida exclusivamente no Keycloak. O cabeçalho apresenta o utilizador autenticado e permite terminar a sessão através do endpoint OIDC com `id_token_hint`. Access, refresh e ID tokens são mantidos apenas em memória; não são guardados em `localStorage`. O refresh token é renovado através de uma única operação partilhada quando existem pedidos concorrentes.

Se o volume local do Keycloak já tiver sido criado antes de uma alteração ao ficheiro do realm, a importação não substitui automaticamente o realm existente. Durante desenvolvimento, ajuste o cliente `ltft-web` na consola ou recrie deliberadamente o volume do Keycloak depois de confirmar que não contém utilizadores necessários.

## Dados locais de clientes

O frontend não contém clientes ou serviços mock. Para preencher a base local com 200 clientes fake reproduzíveis, execute a partir da raiz do repositório:

```powershell
Get-Content -LiteralPath .\scripts\seed-local-fake-customers.sql -Raw |
  .\scripts\compose-dev.cmd exec -T customer-postgres psql -U customer -d customer
```

O seed cria até 200 clientes da agência única LTFT, com códigos sequenciais, NIFs com checksum português e estados ativos/inativos. Reexecuções ignoram os registos `FAKE-SEED-*` já existentes, sem apagar clientes nem envios. É exclusivo para testes locais; não executa a sincronização cliente–destinatário da API e pode deixar intervalos na numeração.

### Gestão JML

Administradores acedem a `/admin/utilizadores` através da opção `Gerir utilizadores` no menu do cabeçalho. A página permite criar utilizadores com password temporária, substituir o perfil da plataforma e desativar contas com revogação de sessões.

O backend usa o cliente confidencial `ltft-jml-service`. Num realm já existente, crie esse cliente com `Service accounts roles` ativo, configure o segredo definido em `KEYCLOAK_JML_CLIENT_SECRET` e atribua à conta técnica as client roles `manage-users`, `view-users`, `query-users` e `view-realm` do cliente `realm-management`. Não exponha esse segredo no frontend. As chamadas administrativas usam timeouts configuráveis por `KEYCLOAK_CONNECT_TIMEOUT` e `KEYCLOAK_READ_TIMEOUT`. Se um Joiner falhar depois de criar a identidade, a operação elimina compensatoriamente o utilizador parcial e tenta conservar uma decisão local desativada. Mover e Leaver persistem primeiro a nova decisão local numa transação independente: uma falha posterior no Keycloak mantém o acesso fechado e exige repetição administrativa, em vez de voltar a aceitar o token antigo. Falhas de compensação ficam associadas à exceção original para diagnóstico interno sem serem expostas ao frontend.

O primeiro módulo funcional permite criar, listar e editar clientes em `http://localhost:5173/clientes`. A API paginada está disponível em `/api/customers`, com um máximo de 50 clientes por pedido. A pesquisa é executada no backend através de `query` e pode ser combinada com o filtro booleano `active`; código, designação, NIF, contactos, localidade e agência são pesquisáveis.

A ficha de cliente separa dados gerais/contactos dos dados de faturação. A identificação é LTFT em toda a plataforma, sem distinguir Fafe/Taipas por agência. O código interno de seis dígitos é atribuído na criação por um contador transacional único, sem prefixo geográfico (base vazia: `000001`). A migração preserva os códigos/IDs existentes e inicia o contador acima dos códigos já usados/reservados. Cód. Conta, Ref. Faturação e câmbio permanecem opcionais e em avaliação; não existe integração com o Enovo. A futura distinção por fornecedores ainda não foi implementada. Ver `docs/LTFT_UNIFICATION.md`.

### Validação de NIF e VIES

O botão `Validar` na ficha do cliente chama o endpoint protegido `POST /api/vat-validations`. Para NIF portugueses, o backend valida primeiro formato e dígito de controlo. Empresas de países abrangidos são depois consultadas no serviço REST oficial VIES. Para particulares, o VIES não é consultado; fora de Portugal só é verificada a sintaxe genérica do número fiscal.

O resultado é informativo: `não confirmado no VIES` não significa que o NIF ou a empresa não existem. Quando a resposta
é `VALID` e o fornecedor disponibiliza os dados, o frontend preenche em tempo real a designação social, morada fiscal,
código postal e localidade. Valores vazios ou `---` não substituem o que o utilizador já escreveu e os campos continuam
editáveis; o operador deve confirmar a informação antes de criar o cliente. Uma indisponibilidade do VIES não bloqueia
a criação do cliente. Não é necessária API key. URL, timeouts, tentativas e limite de concorrência podem ser configurados
através de `VIES_BASE_URL`, `VIES_CONNECT_TIMEOUT`, `VIES_READ_TIMEOUT`, `VIES_MAX_ATTEMPTS`, `VIES_RETRY_DELAY` e
`VIES_MAX_CONCURRENT_REQUESTS`.

As decisões, contrato e limitações estão documentados em [`docs/vies-integration.md`](docs/vies-integration.md).

A conta do cliente está disponível em `/clientes/{id}/conta`. Os serviços são lidos dos envios persistidos através de `GET /api/customers/{id}/services`; os filtros por estado e data e a geração do resumo PDF usam esses dados reais da base local.

### Tabelas de preços

O módulo de configuração comercial usa rotas autónomas, sem categorias Business Parcel ou Express Parcel. Administradores podem criar, editar e eliminar rotas enquanto a tabela está em rascunho; administradores e contabilidade podem consultar preços e simular o custo de um envio em `/configuracao/tabelas-precos`. O cálculo considera peso real e volumétrico, escalões, quilograma adicional, combustível e IVA. O serviço autónomo corre na porta `8086`, é o único proprietário da base `pricing` e é consumido pelo frontend e pelo `shipment-service`. Não existe ainda ligação à GLS nem geração de faturas.

### Serviços operacionais e zonas

O catálogo de serviços está disponível em `/configuracao/servicos`; grupos são geridos em `/configuracao/grupos-servicos` e zonas de faturação em `/billing/zones`. O serviço autónomo corre na porta `8085` e é dono da base `catalog`. Reúne identidade, trânsito por zona, regras futuras de cálculo, limites físicos, horários, recolhas associadas, capacidades e restrições por cliente/agência. Apenas administradores alteram estes dados.

Serviços operacionais e rotas de preços permanecem independentes. A arquitetura, regras e endpoints estão documentados em [`docs/OPERATIONAL_SERVICES.md`](docs/OPERATIONAL_SERVICES.md).

### Envios locais

`POST /api/shipments` cria um envio transacional: valida o cliente, calcula o preço, confirma que o país do destinatário corresponde à rota e cria ou reutiliza o destinatário antes de persistir o envio. ADMIN, OPERATOR e FRONT_DESK podem criar; ADMIN, OPERATOR, ACCOUNTING e FRONT_DESK podem consultar `GET /api/shipments`. Cada registo conserva fotografias dos dados comerciais usados no momento da criação, estados logístico e de pagamento e auditoria do utilizador responsável.

O modelo, as regras e os endpoints estão documentados em [`docs/PRICING.md`](docs/PRICING.md).

## Validação

- Reactor completo (recomendado em Windows): `.\scripts\mvn-docker.cmd clean test`
- Serviço de envios apenas: `.\scripts\mvn-docker.cmd -pl services/shipment-service -am clean test`
- Frontend: `cd frontend && npm run build`

Para planear e executar uma topologia integrada descartável, separada dos dados de desenvolvimento:

```powershell
.\scripts\run-isolated-stack.ps1          # pré-verificação, sem parar serviços
.\scripts\run-isolated-stack.ps1 -Execute # pausa controlada, testes e reposição
```

O projeto Compose de testes chama-se `gls-management-platform-test`; as bases PostgreSQL e os dados do Keycloak usam
`tmpfs` e são descartados quando os respetivos contentores de teste param. Não deve ser usado para trabalho manual.
O comando faz o build de forma sequencial e usa limites de memória próprios. A execução completa exige Docker com
pelo menos 3,5 GiB e recusa arrancar se encontrar contentores de outros projetos em execução. A pré-verificação não
garante que a memória do computador esteja disponível durante toda a execução.

Os testes integrados de escrita verificam os contentores, as redes e as bases temporárias antes de arrancar; se o
isolamento não puder ser confirmado, recusam executar. O perfil de testes usa as mesmas portas locais `8090` e `8180`
da aplicação de trabalho. Para não voltar a sobrecarregar o Docker, o comando com `-Execute` pausa os serviços da
aplicação de trabalho que estavam ligados e tenta repô-los no fim, incluindo em caso de falha. A pausa é real: combine
primeiro com quem estiver a usar a aplicação. Para obter um resumo com **APROVADO**, **FALHADO** e **NÃO EXECUTADO**:

```powershell
node scripts/run-isolated-tests.mjs
```

O comando executa testes simulados sem escrita e só executa testes integrados se a topologia isolada estiver ativa.
Um resultado não executado não significa que o teste tenha passado. Os testes existentes podem precisar de atualização
para acompanhar alterações nas interfaces ou nos dados de exemplo.

O runner Maven usa Maven 3.9.11 e Java 21 dentro de Docker, reutiliza o volume
`ltft-maven-cache` e aceita os mesmos goals e opções do comando `mvn`. Desta forma,
o build não depende de uma instalação Maven no Windows e evita falhas do `ZipFS`
do JDK observadas em ambientes Windows isolados. É necessário ter o Docker Desktop
ativo. O goal `clean` é recomendado para não reutilizar classes `target` produzidas
no Windows quando o build corre no contentor Linux. Por exemplo, para produzir os
artefactos sem executar testes:

```powershell
.\scripts\mvn-docker.cmd clean -DskipTests package
```

### Testes E2E de segurança

O script `scripts/security-e2e.mjs` valida login, logout, recuperação da sessão após refresh/deep-link, as fronteiras dos perfis `ADMIN`, `OPERATOR`, `ACCOUNTING`, `CUSTOMER`, `DRIVER` e `FRONT_DESK` e o ciclo Joiner–Mover–Leaver através da plataforma. A CI confirma adicionalmente os três eventos `JOINER`, `MOVER` e `LEAVER` na tabela de auditoria PostgreSQL. O próprio teste cria utilizadores temporários no Keycloak e remove-os no fim; passwords e tokens não são guardados no repositório.

Com as bases PostgreSQL dos microserviços, Keycloak, API Gateway e frontend ativos, instale `playwright` como dependência de desenvolvimento do frontend e execute a partir da raiz:

```powershell
$env:KEYCLOAK_ADMIN = '<administrador-local>'
$env:KEYCLOAK_ADMIN_PASSWORD = '<password-local>'
node .\scripts\security-e2e.mjs
```

Opcionalmente, `PLAYWRIGHT_EXECUTABLE_PATH` pode indicar um Chromium/Chrome já instalado. Nunca use credenciais de produção nestes testes locais.

## Integração GLS

A integração está isolada pela interface `CarrierProvider`. Nesta fase só existe `MockGlsCarrierProvider`; não foram assumidos endpoints, autenticação, payloads ou códigos da GLS.

## Identidade e acesso

O âmbito de autenticação, autorização e gestão Joiner–Mover–Leaver está definido em [`docs/identity-and-access.md`](docs/identity-and-access.md).
O estado consolidado do produto e as validações operacionais encontram-se em [`docs/IMPLEMENTATION_STATUS.md`](docs/IMPLEMENTATION_STATUS.md).
