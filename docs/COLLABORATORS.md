# Colaboradores e contas de acesso

## Separação de responsabilidades

- **Entidades → Colaboradores → Novo colaborador** guarda uma ficha no Workforce.
- **Administração → Utilizadores** lista também colaboradores sem conta, como
  **Sem conta / acesso inativo**. O botão da linha abre uma vista lateral para rever
  nome, apelido, username, e-mail, perfil e definir/confirmar a password.
  Mostrar/ocultar só revela o valor em introdução, nunca uma password do Keycloak.
  A opção de alteração no primeiro login está ligada por omissão; pode ser desligada.
- Não se criam contas implicitamente ao guardar colaboradores, nem fichas ao criar
  contas. A associação explícita usa UUIDs e fica na base Identity; não se tenta
  adivinhar associações por e-mail ou username. O botão geral mantém criação de contas
  independentes para compatibilidade. A entrada adicional do menu foi removida.
- O catálogo de perfis da ficha não atribui permissões. Estas são geridas pelo JML.
  Não se aceita CUSTOMER como perfil de colaborador.

## Persistência e consulta

Migration aditiva `workforce-service/V2__collaborators.sql`, exclusivamente na base
Workforce, com FKs para perfis/categorias. Código sequencial automático `COL-000001`,
UUID interno, nome, perfil, categoria opcional, agência, ativo, detalhes e auditoria.
Sequências podem apresentar intervalos; não se promete numeração sem falhas.

Os detalhes incluem dados profissionais, contactos, residência, emergência,
fiscais/familiares, formação, banco, redes sociais e notas. A API aceita apenas as
chaves declaradas no formulário. Não guarda passwords nem credenciais Keycloak.
Datas e e-mails são validados; NIF português verifica o dígito de controlo, NISS o
formato de 11 dígitos, IBAN checksum e comprimento português, SWIFT o formato.
Não são verificações de titularidade nem consultas a registos oficiais.

Endpoints, todos ADMIN, incluindo HEAD:

- `POST /api/collaborators`: cria, resposta 201 e auditoria baseada no JWT.
- `GET /api/collaborators?query=&active=true&page=0&size=25`: pesquisa por nome/código,
  filtro ativo opcional; tamanho máximo 100. Resumo não contém dados bancários/fiscais.
- `GET /api/collaborators/{id}`: consulta completa da ficha e auditoria.
- `GET /api/admin/users/collaborator-links`: associações persistidas (ADMIN).
- `POST /api/admin/users`: aceita `collaboratorId` opcional e `requirePasswordChange`
  opcional (omissão mantém password temporária). Valida ficha ativa no Workforce
  usando o JWT do administrador, reserva UUID único antes de criar no Keycloak e
  guarda o identificador devolvido. CUSTOMER não é permitido em contas associadas.
  Password não é guardada no Workforce/Identity nem devolvida na resposta.

Migration Identity `V2__collaborator_accounts.sql`: UUID único por colaborador,
ID Keycloak único, versão e auditoria da associação. Os serviços mantêm bases distintas.
`ltft.identity.workforce-url` configura a ligação interna; omissão Compose:
`http://workforce-service:8083`. Execução fora do Compose deve configurar esse endereço.
Se uma conta for apagada diretamente no Keycloak, a lista sinaliza reconciliação
necessária e não oferece uma segunda criação automática. Não existe transação
distribuída entre PostgreSQL e Keycloak; falhas de compensação exigem diagnóstico.

O Gateway encaminha para Workforce, com autenticação/revogação existentes.
As fichas não entram no cache de catálogos de referência. Erros não reproduzem
dados pessoais e incluem a referência de correlação quando disponível.

O botão de gravação bloqueia submissões simultâneas, valida obrigatórios e regressa
à lista após sucesso. Em caso de timeout, consultar a lista antes de repetir: a
conclusão no servidor pode ser posterior ao erro de comunicação.

## Limitações explícitas

- Fotografia desativada e identificada como indisponível; não se descarta um ficheiro
  selecionado silenciosamente nem se finge que está guardado.
- Este incremento permite criar, pesquisar e consultar. Edição/desativação da ficha,
  salários e férias/presenças são trabalho posterior.
- Alteração de perfil de uma conta existente abre vista lateral e mantém JML/auditoria.
  Alteração posterior da password não faz parte deste formulário de criação.
  Nenhum segredo administrativo é enviado ao browser.

## Verificações

`npm run build` em `frontend`.

Java: `CollaboratorServiceTest`, `CollaboratorSecurityTest`,
`ReferenceCatalogSecurityTest` no reactor Workforce.

`node scripts/collaborators-e2e.mjs`: stack local atualizada, frontend, Chrome e
Playwright em `work/e2e-runtime`. Testa login real, criação/pesquisa/recarregamento/
consulta da ficha, validações e criação explícita de uma conta Keycloak DRIVER.
Limpa somente a ficha e contas temporárias com identificadores aleatórios próprios;
mantém a auditoria JML. Não executar contra produção.

Estado em 24/09/2026: build frontend aprovado; 15 testes Identity (lifecycle,
Keycloak, opções de password e autorização GET/HEAD/POST) aprovados. Os 13 testes
Workforce selecionados foram aprovados no incremento da ficha.
E2E real aprovado: ficha persistida, lista sem acesso, confirmação/visibilidade da
password, conta Keycloak com password não temporária, ligação persistida após reload,
duplicado 409 e alteração de perfil DRIVER → OPERATOR. Dados aleatórios removidos;
auditoria JML preservada. A primeira tentativa após reinício sofreu timeouts JML
durante execução Maven paralela; repetição sem Maven passou. Isto não fecha a
questão global de latência no arranque nem equivale à matriz E2E completa.

## Ficha de recursos humanos — 01/10/2026

O nome e o botão Consultar abrem agora Dados pessoais, Contrato e Salário,
Cartões e Validades, Horários de Trabalho, Férias e Ausências e Documentos.
Persistência, limites funcionais, proteção dos anexos e resultados de validação
estão em [COLLABORATOR_DOSSIER.md](COLLABORATOR_DOSSIER.md).
