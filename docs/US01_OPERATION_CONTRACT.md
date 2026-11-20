# US01 — recuperação e operações únicas

## Leituras

GET/HEAD autenticados recuperam automaticamente de falhas de rede, transferência
interrompida do corpo, timeout e HTTP 408/429/500/502/503/504. Intervalos de 1, 2 e
4 segundos; depois 30 segundos, respeitando `Retry-After`. Não existe botão para
repetir uma falha transitória. Os dados anteriores permanecem visíveis com aviso
de possível desatualização. Uma falha inicial não é apresentada como lista vazia.

Navegação, desmontagem de páginas/modais e logout cancelam leituras. Pedidos
substituídos nas listas são cancelados; uma resposta antiga não substitui a nova.
400/401/403/404/409/422 não são recuperados como erros de rede.

Tokens mantêm-se apenas em memória. A renovação é partilhada entre pedidos
concorrentes. Falhas transitórias não apagam a sessão; rejeição de credenciais
limpa a sessão e desmonta a área autenticada. Uma renovação atrasada não pode
repor uma sessão terminada. O refresh usa SSO e preserva o caminho da página.

## Escritas

O frontend envia `Idempotency-Key` nos POST/PUT/PATCH/DELETE. Cliques simultâneos
com o mesmo conteúdo partilham a operação e uma janela curta de sucesso evita
duplicação por duplo clique. O `sessionStorage` guarda apenas hashes e chaves
aleatórias de operações por confirmar, nunca dados pessoais, corpos ou tokens.
Essas chaves sobrevivem ao refresh da página, não ao encerramento da sessão do
navegador. Outros clientes da API devem conservar e reutilizar a mesma chave.

Cada serviço persiste `request_operations` na sua própria base PostgreSQL. Uma
reserva única por utilizador/chave é confirmada ANTES de executar o controlador.
As reservas não são removidas nem reutilizadas automaticamente, mesmo se a
operação falhar, existir rollback ou o processo reiniciar. Isto protege também
operações com efeitos noutros serviços. Não há repetição cega de escritas.

Após perda da resposta, o frontend envia o mesmo pedido com
`Idempotency-Status: true`. Este pedido consulta o registo sem executar a ação.
Usa o mesmo URL/método e passa novamente por autenticação, autorização e JML.
O resultado só é devolvido ao mesmo utilizador, com permissões e conteúdo iguais.

| Estado | Comportamento |
| --- | --- |
| `ABSENT` | O serviço ainda não recebeu a operação; é permitido enviar com a MESMA chave. Uma chegada tardia concorre pela mesma reserva única. |
| `PENDING` | A execução está em curso; consultar automaticamente, sem executar novamente. |
| `COMPLETE` | Devolver o resultado guardado, incluindo o ID original. |
| `UNKNOWN` | Não foi possível confirmar o resultado; bloquear reenvio. |
| `CONFLICT` | A chave foi usada com outro conteúdo; rejeitar. |
| `DENIED` | Identidade/permissões não permitem consultar o resultado. |

JSON e uploads multipart são suportados. Nos uploads a impressão digital depende
dos ficheiros/campos, não do separador multipart aleatório. Reservas, consulta e
resposta passam por limites de tamanho e pelas políticas de acesso existentes.

Os corpos das respostas podem conter os dados normais da entidade criada. Ficam
na mesma base protegida do serviço por uma janela de reprodução de 24 horas.
Depois dessa janela não são devolvidos. Uma limpeza acionada por operações,
no máximo uma vez por hora enquanto existir tráfego, remove os corpos expirados;
mantém a reserva mínima para nunca reutilizar uma chave antiga.

### Limite deliberado de segurança

Se o processo parar entre o efeito de negócio e a confirmação do resultado,
não se presume que a operação falhou. Após 120 segundos, uma reserva pendente é
apresentada como resultado desconhecido; não é reenviada. É necessária verificação
operacional do registo antes de qualquer nova ação. Mudar o conteúdo do formulário
não contorna o bloqueio de uma operação por confirmar na mesma área.

Não se promete disponibilidade durante uma falha permanente da infraestrutura.
A aplicação mantém a recuperação automática das leituras e não inventa resultados.

## Infraestrutura local

O serviço de identidade mantém a saúde DOWN enquanto não confirmar a validação
do token e o acesso real à base de dados. Recupera a cada cinco segundos sem
encerrar por uma falha transitória do Keycloak. Nenhuma validação foi desativada.
Na própria identidade o validador remoto partilhado está desativado apenas para
evitar uma chamada recursiva ao próprio serviço; o validador JWT nativo permanece.

Os serviços locais de negócio podem usar até dois CPUs durante arranque/picos,
sem reservar esses CPUs nem aumentar os limites de memória. Cada teto pode ser
ajustado por `DEV_PICKUP_CPUS`, `DEV_CUSTOMER_CPUS`, `DEV_PRICING_CPUS` e
`DEV_SHIPMENT_CPUS`.

## Verificação reproduzível

- `node scripts/read-recovery-check.mjs`
- `node scripts/auth-recovery-check.mjs`
- `node scripts/write-recovery-check.mjs`
- `node scripts/us01-browser-check.mjs` (Vite em 5173; APIs simuladas)
- `node scripts/us01-integration-check.mjs` (stack local; cria e remove apenas os próprios dados de teste)
- `npm run build --prefix frontend`
- `mvn test` (Java 21; módulos de segurança, gateway e serviços)

O teste integrado exige permissão para criar um utilizador temporário e um ponto
Pickup de teste e para reiniciar apenas `pickup-service`. Não deve ser executado
contra produção. Não imprime credenciais ou respostas pessoais. Os utilizadores e
pontos de teste deste script são removidos no final; auditorias/reservas técnicas
continuam sujeitas à retenção normal.
