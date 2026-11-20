# Identificação única LTFT — 24/09/2026

## Âmbito

Toda a aplicação ativa passa a aceitar apenas `LTFT` como agência: clientes,
colaboradores, agências de faturação/autorizadas dos fornecedores e restrições de
serviços operacionais. Frontend, validações, enums, dados persistidos e testes usam
o mesmo valor. Não existe uma permissão por Fafe/Taipas; as roles JML mantêm-se.

Nomes/moradas e referências a fornecedores (incluindo GLS Fafe/GLS Taipas) não são
fundidos nem renomeados. A futura distinção por fornecedores está fora deste âmbito.
Envios, preços e Pickup não possuem enums de agência para alterar; preservam os seus
IDs e ligações aos restantes domínios.

## Dados e numeração

- Customer V2: agência LTFT e contador único de seis dígitos, sem prefixo geográfico.
  Numa instalação vazia começa em 000001. Na atualização continua acima dos códigos
  numéricos de clientes/destinatários e dos intervalos já alocados pelos contadores
  antigos. Limite 999999; esgotamento não reutiliza códigos.
- Códigos existentes, UUIDs, NIFs e relações não são renumerados.
- Workforce V3: atualiza agência e auditoria; não altera perfil nem conta Keycloak.
- Catalog V5: converte JSON de fornecedores e agências bloqueadas; atualiza versões
  para impedir que formulários antigos sobrescrevam silenciosamente a migração.
  Bloqueios de qualquer agência antiga tornam-se bloqueio LTFT, sem duplicados.
  Rever operacionalmente estes bloqueios se pretender disponibilizar o serviço.
- API e constraints rejeitam as agências antigas em novas escritas. Não existe alias
  de compatibilidade que permita reintroduzi-las.

As migrations anteriores permanecem imutáveis para preservar checksums Flyway.
As referências antigas são intencionais nas migrations/testes de atualização e
no diretório histórico `backend/`, que não integra o reactor Maven nem o Compose
ativos. Não reativar o backend legado para usar esta funcionalidade.

## Operação

Antes de atualizar os três serviços, parar temporariamente os respetivos escritores
e obter dumps PostgreSQL de customer, workforce e catalog em `work/runtime/` (ignorado
pelo Git). Esses dumps contêm dados pessoais e não devem ser publicados.
Arrancar as imagens novas aplica as migrations Flyway; atualizar o browser de seguida.
Não fazer downgrade apenas da imagem: versões antigas não compreendem LTFT.
Se necessário, repor cada base a partir do dump prévio junto com as imagens anteriores,
durante manutenção e antes de aceitar novas escritas. Não apagar volumes.

## Validação

- `node scripts/test-ltft-migrations.mjs`: PostgreSQL efémero e isolado; bases vazias
  e populadas, códigos preservados, contadores, deduplicação de restrições, JSON,
  constraints e seed local reexecutável. Remove apenas o contentor de teste próprio.
- `mvn test` (reactor completo pelo script Docker): testes de todos os microserviços.
- `npm run build --prefix frontend`.
- `node scripts/ltft-agency-e2e.mjs`: browser/OIDC/Gateway, criação concorrente de
  clientes, códigos únicos, edição/consulta, rejeição de agências antigas e restrições.
- `node scripts/suppliers-e2e.mjs`, `node scripts/collaborators-e2e.mjs` e
  `node scripts/additional-fees-e2e.mjs`: regressão dos módulos relacionados.

Resultados: reactor Maven com 222 testes aprovados (zero falhas/erros/skips), build
frontend e sete verificações PostgreSQL isoladas aprovados. Dumps prévios e comparação
dos dados locais confirmaram preservação dos códigos e dos campos não migrados.
Em 30/09/2026 passaram os quatro E2E acima: LTFT, fornecedores, colaboradores/Keycloak
e taxas adicionais. Logs locais em `work/runtime/*20260930.log` (não versionados).

### Diagnóstico dos 504 e recursos de desenvolvimento

O primeiro POST de grupo de serviços com limite de 0.5 CPU devolveu 504 no Gateway
aos 8 segundos; o catálogo terminou com 201 aos 15.3 segundos. O cgroup registou
508 períodos limitados em 754 e nenhum evento OOM. Recriado com teto de 2 CPUs,
o primeiro POST passou em 1.08 segundos através do Gateway. Workforce reproduziu
o padrão (201 no backend aos 8.3 segundos, depois do 504); após recriação com
2 CPUs, a criação terminou no backend em 239 ms e o respetivo E2E passou.

`DEV_CATALOG_CPUS` e `DEV_WORKFORCE_CPUS` permitem ajustar estes tetos no Compose
de desenvolvimento; memória, timeouts e autorização não foram relaxados. Não se
trata de reservar dois processadores permanentemente. As observações sustentam
throttling/primeiro uso como fatores; não constituem um teste de carga nem isolam
todos os custos de inicialização.

Limitação observada antes da correção de 01/10/2026: o primeiro login após arranque completo produziu
503 JML e timeouts de leitura. Os testes posteriores passaram com a identidade já
inicializada; não declarar o arranque a frio integralmente resolvido.

Revalidação em 30/09/2026: reiniciados Keycloak, Identity, Gateway e os restantes
serviços Java (PostgreSQL/Redis e volumes preservados). O modo
`node scripts/ltft-agency-e2e.mjs --cold-login-only` observou 503 nos primeiros
pedidos de clientes, categorias profissionais e perfis. Para os mesmos traceIds,
o Gateway excedeu o timeout JML de 5 s e Identity terminou com 200 em 12.7–13.1 s.
Nenhum evento OOM no cgroup de Identity. A execução original terminou também por
timeout de espera de networkidle; o teste passou a observar os três recursos
explicitamente, sem depender de HMR/retries da UI. Esta revisão da espera teve
apenas validação de sintaxe; não houve novo arranque a frio após a revisão.
Log da falha original: `work/runtime/cold-login-20260930.log`.

Correção: `AccessDecisionReadiness` mantém o healthcheck DOWN até
obter e validar um token da conta técnica JML existente, com o `JwtDecoder` real,
e executar a leitura transacional de estado JML. Não cria utilizadores, não altera
permissões nem introduz cache de decisões. As chaves públicas continuam a usar o
comportamento normal do decoder (incluindo renovação); issuer, assinatura e validade
não são dispensados. Falhas na autenticação inicial abortam o arranque com mensagem
sanitizada. Isto torna as credenciais técnicas válidas um requisito de arranque do
Identity; em caso de falha corrigir a configuração, não desativar a verificação.
O healthcheck de ligação PostgreSQL continua responsável por falhas posteriores
da base. Nenhum timeout JML nem limite de memória foi aumentado.

O Keycloak local também precisava de um hostname estável: sem `KC_HOSTNAME`, o
discovery interno anunciava `http://keycloak:8080/realms/ltft`, diferente do issuer
`http://localhost:8180/realms/ltft` validado pelos serviços. `compose.yaml` fixa o
hostname público `http://localhost:8180`, coerente com os resource servers dos
ambientes dev/test. As chamadas internas e JWKS continuam pela rede Docker.
Não aceitar múltiplos issuers nem desativar a validação para contornar esta diferença.

Validação em 01/10/2026: 23 testes Identity aprovados; build da imagem aprovado.
Primeiro login após reiniciar Keycloak e todos os serviços Java: clientes, categorias
e perfis responderam 200 sem retry do teste, sem 503/504 no Gateway. As primeiras
decisões Identity demoraram 2.25–2.26 s e as seguintes 14–24 ms. Discovery interno
e externo verificados iguais. Log: `work/runtime/cold-login-fixed-20261001.log`.
PostgreSQL/Redis permaneceram ligados: este teste verifica arranque a frio das JVM,
não recuperação de uma máquina Docker inteiramente reiniciada. A segunda execução
também passou sem erros: decisões iniciais em 2.79–3.10 s, mantendo timeout de 5 s.
Log: `work/runtime/cold-login-fixed-repeat-20261001.log`. Não é uma garantia de
latência sob sobrecarga: a aplicação continua a bloquear pedidos se JML falhar.

Regressão posterior de 01/10: LTFT e fornecedores passaram. A primeira criação
de colaborador voltou a produzir 504 com CPU=2: Workforce terminou em 8.109 s,
com 201, enquanto a consulta JML desse pedido demorou 24 ms. TraceId:
`57fa5009-6774-4565-a9e9-128c23cfa88c`. Isto é uma pendência distinta do arranque
JML corrigido, não uma rejeição de acesso. Sem eventos OOM; a amostra de cgroup
registava apenas 166 ms acumulados de throttling, pelo que não se deve atribuir
esta ocorrência exclusivamente ao limite de CPU. A limpeza foi verificada:
nenhum colaborador E2E residual. Não declarar toda a regressão a frio fechada.
Com os serviços inicializados, colaboradores/contas Keycloak e taxas adicionais
passaram. Logs: `work/runtime/collaborators-e2e-jml-fixed-warm-20261001.log` e
`work/runtime/additional-fees-e2e-jml-fixed-warm-20261001.log`. A passagem a quente
não elimina a pendência acima.

Os scripts E2E são exclusivos para a stack local e limpam os seus registos aleatórios;
auditoria JML é preservada. Um timeout de escrita não prova rollback: dois grupos
de teste foram gravados depois da limpeza e removidos posteriormente por código e
criador exatos. Em caso de novo timeout, verificar conclusão no backend antes de
repetir a escrita ou dar a limpeza por concluída. Não repetir POST automaticamente.
