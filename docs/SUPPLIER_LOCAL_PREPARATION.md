# Preparação local do serviço de fornecedores

Os ficheiros `compose.supplier.dev.yaml` e `compose.supplier-cutover.dev.yaml`
são opcionais e destinam-se exclusivamente ao ambiente local. Não constituem
configuração de produção e **não estão autorizados para efetuar o corte**. Não
os combinar com `compose.test.yaml` ou com os overlays de teste, que usam bases
descartáveis e credenciais próprias de teste.

## Perfil de teste com menos memória

`compose.light.test.yaml` é um overlay opcional apenas para testes. Mantém os
serviços reais, a proteção dos pedidos antigos, as bases em `tmpfs` e as
verificações de saúde. Reduz os limites da JVM, da autenticação e da cache do
PostgreSQL; não deve ser combinado com `compose.dev.yaml` nem usado em produção.

Para o cenário isolado de fornecedores vazios, adicionar o overlay **por último**:

```powershell
docker compose -f compose.yaml -f compose.test.yaml -f compose.supplier-split.test.yaml -f compose.supplier-empty-cutover.test.yaml -f compose.light.test.yaml up -d --no-build
```

Os testes de configuração passaram. Num ensaio isolado com este perfil, passaram
as verificações de autenticação, recolha, destino, serviço, preço, persistência
após atualização da página e edição, incluindo alterações simultâneas. Foram
observados pedidos interrompidos por timeout, pelo que o resultado não demonstra
desempenho satisfatório. A saída final e o código de saída do processo de teste
não ficaram disponíveis; não é possível certificar a conclusão integral do ensaio.
Guias, etiquetas e processamento ou entrega de notificações não foram testados.
As bases de teste usavam `tmpfs` e os seus dados fictícios foram descartados ao
parar os contentores. Não iniciar a topologia completa quando o computador
estiver sem recursos, nem usar este ensaio para justificar um corte real.

## Âmbito revisto: fornecedores novos

Atualização: foi posteriormente autorizada a preservação e migração dos
fornecedores existentes, certificados e ligações dos envios. A ferramenta
`SupplierOnlyMigrator` prepara apenas essa cópia, sem transferir taxas nem
reservas antigas. O ensaio na CI passou com dados fictícios, mas isso não
constitui autorização para executar uma cópia real sem confirmar backups,
escritores parados, base de destino vazia, proteção ativa e recuperação.
O caminho de fornecedores vazios abaixo é mantido como histórico e não deve
ser usado para ocultar os fornecedores existentes.

A criação da base de fornecedores sem uma ativação final faz os lançadores
locais bloquear o arranque legado, para impedir escritas divergentes. A ativação
exige a confirmação do destino e das ligações, backups atuais e restaurados,
CI aprovada e um plano de recuperação depois de novas escritas. O indicador
`LTFT_SUPPLIER_CUTOVER_ACTIVE=true` no ambiente local deve ser configurado
apenas depois dessas verificações, com os serviços parados; não o alterar
manualmente para contornar o bloqueio. Uma reversão após novas escritas não é
conseguida removendo o indicador nem trocando o encaminhamento.

Na decisão anterior, o utilizador não pretendia migrar fornecedores; essa decisão
foi substituída pela autorização acima. As zonas, códigos postais e referências
respetivas continuam na base de catálogo existente. Não apagar nem recriar essa
base, e manter os identificadores e associações já usados pelos serviços.
As bases antigas ficam intactas: não migrar não significa autorização para as
apagar. Os preços e taxas mantêm-se nas respetivas bases e encaminhamentos atuais.

Na manutenção de 2026-12-02, o utilizador confirmou que não autoriza copiar
as reservas técnicas antigas. A aplicação pode consultar uma operação antiga e,
perante a resposta ABSENT de uma base nova, reenviar a mesma chave. Foi preparada
uma verificação autenticada no catálogo que bloqueia reservas antigas sem as
copiar e falha em segurança se o catálogo estiver indisponível. Testes unitários
e um ensaio entre serviços passaram; o ensaio completo de envio com esta proteção
ligada falhou por timeout na pesquisa de clientes. Não ativar o corte antes de
repetir o circuito completo e validar a reversão. As cópias de catálogo e preços foram restauradas e
comparadas com a origem durante a manutenção, sem alterar os dados originais.

O overlay `compose.supplier-empty-cutover.dev.yaml` prepara um encaminhamento
alternativo que apenas troca o destino dos fornecedores; não ativa a gestão de
taxas na base de preços. Ainda não deve ser ativado: é necessário demonstrar numa
topologia isolada que as taxas e os envios não dependem de fornecedores antigos,
verificar o comportamento dos pedidos antigos repetidos e assegurar que a base de
destino é nova e vazia de dados de fornecedores. As categorias predefinidas
criadas por Flyway não são fornecedores. A reversão após novas escritas também
requer um procedimento próprio; retirar o overlay não move esses novos dados.

O primeiro overlay define uma base PostgreSQL com volume persistente separado e
o `supplier-service`, ambos sob o perfil `supplier-preparation`. Não muda o
destino dos pedidos, não ativa taxas próprias em preços e não copia dados. O
arranque do serviço inicializa o esquema Flyway e as categorias predefinidas no
novo volume; não é uma reconciliação. Não há portas de base de dados publicadas.

Antes de qualquer utilização, configurar uma password nova e exclusiva em
`SUPPLIER_POSTGRES_PASSWORD`, num ambiente local protegido ou no `.env` local
ignorado pelo Git. Não colocar a password neste repositório, em comandos ou na
conversa. O inicializador local atual **não gera** este segredo. Os valores
opcionais `SUPPLIER_POSTGRES_DB` e `SUPPLIER_POSTGRES_USER` são `supplier` por
defeito; alterar credenciais de um volume existente não altera automaticamente a
password guardada na base. Nunca apagar ou recriar um volume para resolver isso.

Depois de as imagens serem validadas e de a manutenção ser planeada, o overlay de
preparação pode ser explicitamente selecionado com `compose.yaml`,
`compose.dev.yaml` e o perfil `supplier-preparation`. Parar todos os escritores
antes da migração, incluindo o próprio serviço de fornecedores após a criação do
esquema, mantendo disponíveis as três bases necessárias à ferramenta de cópia.
Flags de confirmação não substituem a verificação de que os escritores pararam.

O segundo overlay altera em conjunto o encaminhamento de fornecedores e taxas e
ativa a leitura de taxas pela base de preços. **Não o incluir** antes de concluir
os testes integrados, atualizar e restaurar cópias de segurança, copiar e
reconciliar os dados reais e definir uma estratégia de recuperação que considere
escritas efetuadas após o corte. Remover o overlay depois dessas escritas não as
devolve ao catálogo e não constitui rollback. A ativação exige também o perfil
`supplier-preparation` e deve ocorrer apenas numa janela de manutenção validada.

As reservas antigas de idempotência têm requisitos adicionais de privacidade,
conflitos e relógios; consultar `SERVICE_SPLIT_MIGRATION.md` e validar a versão
atual das ferramentas antes de qualquer migração. Não remover entradas antigas
para contornar bloqueios. Nunca usar `down -v` para este procedimento.
