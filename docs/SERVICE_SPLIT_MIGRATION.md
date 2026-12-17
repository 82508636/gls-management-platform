# Separação de catálogo, fornecedores e preços — trabalho em curso

## Estado

Os esquemas de destino, uma primeira estrutura do supplier-service e uma
ferramenta inicial de cópia estão preparados. A cópia foi ensaiada apenas com
dados fictícios isolados; **as integrações e a estratégia de corte ainda não
estão concluídas**. O gateway tem rotas de fornecedores preparadas: por defeito
continuam no catálogo; `SUPPLIER_SERVICE_URL` aponta para o novo serviço apenas
depois de a migração e a reconciliação terem sido concluídas. Não executar o corte
para os novos esquemas na base de trabalho enquanto a migração não estiver
implementada e validada em bases isoladas. Os controladores e dados atuais
continuam no catalog-service.

## Propriedade dos dados pretendida

| Origem atual | Destino | Dados a preservar |
| --- | --- | --- |
| Catálogo | supplier-service | `supplier_categories`, `suppliers`, `supplier_addresses`, `supplier_certificates`, `supplier_certificate_history`, `supplier_invoices`, `supplier_payments`, `supplier_payment_allocations`, `supplier_documents`, `supplier_edit_history` e `supplier_code_seq` |
| Catálogo | pricing-service | `additional_fees`, incluindo UUID, configuração, versão e auditoria |
| Catálogo | catalog-service | Grupos, serviços, zonas e respetivas associações |
| Preços | pricing-service | Tabelas, associações, personalizações, valores e históricos existentes |

As tabelas de idempotência `request_operations` não podem ser transferidas sem
antes analisar o âmbito, as operações ainda em curso, o tempo de retenção e
eventuais conflitos de chaves. Manter o serviço de origem como referência até
definir e testar uma estratégia de corte e reconciliação.
Por defeito, o migrador bloqueia a cópia se a origem tiver quaisquer entradas
neste livro. Existe agora uma opção explícita para preservar reservas antigas
sem copiar respostas: recusa janelas de repetição ainda ativas, colisões e
relógios inconsistentes. Essa opção duplica metadados pseudonimizados, não dados
anónimos, e exige também confirmar a sincronização dos relógios dos serviços.
O resultado dos testes isolados não autoriza por si só o corte. Não apagar as
entradas antigas para contornar bloqueios.

O protótipo `SupplierAndFeeMigrator` exige destinos separados, confirmação
explícita de paragem de escritas, bases de destino sem dados reais e permissões
para suspender os dois triggers de histórico durante a transação. Verifica o
esquema, as contagens e hashes dos registos e preserva as sequências. Não pausa
escritas automaticamente nem muda o tráfego. As duas bases de destino têm
transações separadas: se a cópia de taxas falhar depois do commit de fornecedores,
é necessário reconciliar os dois destinos antes de repetir. O protótipo não deve
ser usado na base de trabalho antes da conclusão e validação do procedimento de
corte e dos testes de falha.

O pricing-service contém uma implementação inicial de gestão das taxas em
`/api/pricing/additional-fees`. Essa API e a leitura das taxas na base de preços
estão condicionadas por `LTFT_PRICING_OWN_FEES_ENABLED=true`, desligado por
defeito. A API valida serviços e zonas no catálogo e transportadores no serviço
de fornecedores, sem aceitar silenciosamente a indisponibilidade. A ativação
isolada ainda não constitui o corte: gateway, frontend, ligações de cálculo e
dados migrados têm de ser validados em conjunto antes de a ligar.

As rotas antigas das taxas continuam a apontar ao catálogo por defeito. Em testes
isolados, `ADDITIONAL_FEES_SERVICE_URL` encaminha essas rotas para o serviço de
preços; nesse mesmo ambiente é necessário ativar `LTFT_PRICING_OWN_FEES_ENABLED`
e encaminhar fornecedores para `SUPPLIER_SERVICE_URL`. Alterar apenas uma destas
opções pode separar a leitura e a escrita entre bases diferentes. O ficheiro
`compose.supplier-cutover.test.yaml` reúne estas opções exclusivamente para
testes temporários, em conjunto com os ficheiros de teste e de fornecedores.
Não é uma configuração de produção nem substitui o procedimento de migração.
O verificador de isolamento pode exigir esta topologia através de
`LTFT_TEST_SUPPLIER_CUTOVER=1`.

## Ensaios isolados de 2026-11-06

- Backup de uma origem temporária restaurado noutra base temporária; foram
  comparadas contagens de fornecedores, faturas, pagamentos, liquidações e
  documentos, bem como o conteúdo de um anexo. Isto não valida um backup real.
- Migração de dados fictícios, incluindo anexos e movimentos financeiros,
  reconciliada por tabela; a origem manteve-se intacta e uma segunda cópia foi
  recusada.
- A presença de uma entrada no livro de idempotência da origem bloqueou a cópia
  antes de alterar os destinos.
- Uma divergência intencional no esquema das taxas produziu o estado parcial
  previsto: fornecedores confirmados, taxas revertidas, triggers ativos e
  origem intacta. Não houve tentativa de corte ou recuperação automática.
- Depois da migração, a consulta autenticada do fornecedor/documento e um
  pagamento parcial com repetição da mesma chave foram validados; o saldo foi
  verificado. Criação idempotente de categoria e taxa também passou.
- O teste de envio completo não passou: o browser não observou o pedido de
  gravação após interagir com o formulário. Não foi demonstrada a causa. Houve
  também respostas 504 no gateway com operações posteriormente concluídas;
  algumas foram recuperadas por consulta do estado no teste, mas a causa dos
  tempos de resposta e o comportamento integral no frontend precisam de análise.

Os ensaios reproduzíveis estão em `scripts/supplier-migration-isolated.mjs`,
`scripts/supplier-migration-failure-isolated.mjs` e
`scripts/supplier-cutover-smoke.mjs`; usam apenas o projeto de testes verificado.
Não utilizar estes resultados como autorização para migrar a base de trabalho.

## Nova verificação isolada de 2026-11-27

- A cópia de segurança da origem fictícia foi restaurada noutra base temporária;
  as contagens e o conteúdo de um anexo coincidiram. Não foi testada uma cópia
  da base de trabalho.
- A migração e a reconciliação por tabela passaram; a origem foi preservada,
  uma repetição foi recusada e a existência de entradas no registo de
  idempotência bloqueou a cópia antes de alterar o destino.
- Após a migração, foram consultados um fornecedor e o seu documento; um
  pagamento parcial repetido com a mesma chave não gerou duplicado e o saldo
  ficou correto. A criação idempotente de categoria e taxa e o isolamento das
  escritas nas bases de fornecedores e preços também passaram.
- Uma falha de esquema das taxas confirmou novamente a possibilidade de
  fornecedores já confirmados e taxas revertidas. Os triggers permaneceram
  ativos e a origem intacta; este resultado impede o corte automático.
- Passaram 23 testes de configuração do gateway, regras e permissões de
  fornecedores. Os testes de configuração incluem a nova rota explícita de
  transportadores; o ensaio Docker utilizou a imagem de gateway já existente,
  pelo que essa alteração ainda não foi validada numa imagem reconstruída.
- O circuito completo de envio não foi repetido nesta topologia de corte.
  A validação posterior referida em `ENVIO_VALIDACAO_2026-11-17.md` não deve
  ser interpretada como prova do corte de fornecedores.

Estes resultados não resolvem a transferência segura do registo de
idempotência, não comprovam a reconciliação da base de trabalho e não autorizam
alterar o encaminhamento real. Os testes passaram em dados fictícios isolados.

## Verificação de 2026-12-02

- As imagens de teste corrigidas do gateway e do supplier-service foram
  reconstruídas com sucesso. A rota explícita e a rota antiga de transportadores
  foram exercitadas na topologia de corte isolada.
- A migração opt-in com reservas antigas passou em bases temporárias: recusou
  colisões e janelas ativas, preservou as reservas já existentes em preços e
  copiou reservas sem corpos de resposta. A falha entre commits e a retoma
  idempotente foram também exercitadas com dados fictícios.
- O circuito de envio no frontend passou com a topologia separada, incluindo
  cálculo, gravação, consulta, atualização da página, edição e concorrência.
  A emissão de guias/etiquetas e a entrega de notificações não foram testadas.
- Os primeiros ensaios autenticados sofreram respostas 503/504 devido a prazos
  ultrapassados: foi observado um pedido de identidade com 9,3 s e uma consulta
  de fornecedores com 22,6 s. Os prazos foram aumentados **apenas nos testes**;
  estes resultados não demonstram desempenho aceitável em produção.
- Foram criadas cópias locais encriptadas de catálogo e preços e restauradas em
  PostgreSQL temporário sem rede; contagens, hashes e sequências relevantes
  coincidiram com as origens. As cópias dependem da conta Windows e não
  substituem cópias externas nem uma estratégia de recuperação após falha do PC.

Os dados de trabalho não foram migrados. Antes de alterar o encaminhamento,
continuam a ser necessárias a reconciliação das cópias atuais dos dados reais,
uma janela de manutenção e uma estratégia de reversão que contemple escritas
efetuadas depois do corte.

## Dependências que impedem uma simples cópia

- A validação de taxas consulta diretamente entidades e repositórios de serviços,
  zonas e fornecedores. Após a separação, tem de usar contratos entre serviços
  com as mesmas regras e permissões e sem tratar indisponibilidade como sucesso.
- O endpoint de transportadores usa diretamente o repositório de fornecedores;
  deverá passar a ser assegurado pelo serviço de fornecedores, com compatibilidade
  dos caminhos antigos.
- Preços referenciam taxas por UUID; a cópia tem de conservar os UUIDs e versões.
- Pagamentos e liquidações referenciam faturas e fornecedores. Os documentos em
  BYTEA, históricos, metadados e valores financeiros têm de ser conferidos.
- Os triggers de histórico do destino podem gerar registos adicionais durante a
  importação. A migração precisa de uma estratégia transacional e autorizada para
  evitar auditoria duplicada e voltar a ativar e verificar os triggers.
- A sequência `supplier_code_seq` tem de avançar sem repetir códigos. Não assumir
  que `max(code)` representa sempre o estado correto da sequência de origem.
- É preciso congelar escritas ou implementar captura de alterações até ao corte;
  uma cópia com a origem em utilização pode ficar inconsistente.

## Critérios de corte

1. Confirmar backups recuperáveis e ensaiar a recuperação em ambiente isolado.
2. Aplicar os esquemas nas bases novas e copiar com o serviço de origem em modo
   de manutenção ou com outro mecanismo de captura de alterações validado.
3. Conferir contagens, referências, valores, versões, auditoria, sequência e
   conteúdo dos anexos; um erro deve impedir o corte.
4. Testar permissões, idempotência, taxas, criação e cálculo de envios, conta
   corrente, liquidações, anexos e histórico na topologia com três bases.
5. Encaminhar consumidores e gateway apenas depois da reconciliação. Manter as
   origens intactas e uma estratégia explícita de reversão que considere as
   escritas efetuadas depois do corte.

Os scripts Flyway históricos das bases atuais não devem ser alterados nem as
tabelas de origem removidas durante esta fase.
