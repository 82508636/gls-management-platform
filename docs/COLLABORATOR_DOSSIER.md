# Ficha de colaborador

Na lista de colaboradores, clicar no nome ou em **Consultar** abre a ficha. As secções de recursos humanos só estão disponíveis a administradores, incluindo no backend. O acesso Keycloak continua a ser gerido em Admin > Utilizadores, sem criação de conta ou impersonação nesta ficha.

## Secções

- Dados pessoais: edição do nome e dos campos pessoais para ADMIN (inclui gerência, que utiliza ADMIN). Gravação em `PUT /api/collaborators/{id}/personal-data`, com validação, auditoria e bloqueio de edições desatualizadas através de `updatedAt`. Não altera código, perfil, categoria, agência, estado ou contas Keycloak. Ao fechar/mudar de aba, alterações pendentes pedem confirmação antes de serem descartadas.
- Cabeçalho: nome, perfil, categoria e agência/estado separados por pontos, com indicador verde para ativo e cinzento para inativo; utiliza as designações existentes no catálogo.
  Mantém o saldo de férias, sem contador de documentos ou estado de gravação no cabeçalho. As seis abas têm ícones decorativos SVG e mantêm os nomes acessíveis.

Validação da edição pessoal (02/10/2026): build frontend aprovado, 31 testes workforce e 17 das bibliotecas aprovados; E2E real aprovou alteração da localidade, persistência, perfil inalterado, conflito 409, seis ícones e regressão da ficha/Keycloak. Registos temporários removidos. Relatório: `work/runtime/collaborator-personal-e2e-verified.log`.
- Contrato e Salário: valores manuais, extras, percentagens, dias de trabalho, férias anuais, ajudas nacionais/ibéricas/internacionais, ADR/CAM, associação a fornecedor, área comercial e contratos com datas/aviso.
- Cartões e Validades: oito tipos sugeridos e certificados personalizados, número, emissão, validade, antecedência e notas. Avisos visuais, sem envio de notificações.
  Desde 02/10/2026, os oito tipos aparecem numa tabela editável em linha, com tipografia compacta. As sugestões intactas não criam registos; documentos existentes, incluindo nomes repetidos, são preservados. Gravar/Guardar ficha aplica as alterações em conjunto. Validação local de designação, datas e aviso complementa a validação do backend.
- Horários de Trabalho: início/fim, matrícula, utilização, quilómetros, percurso, duração e distância calculadas; pesquisa, intervalo de datas e CSV.
- Férias e Ausências: tipos 100–103, 200–206, 300–303, 400–402, 500, 900 e 901 das referências, dias/horas, quantidade manual, estado, remuneração, alimentação, notas, ajustes, calendário anual do colaborador e CSV.
- Documentos: título, tipo, upload, pesquisa, download autenticado e eliminação confirmada.

**Limites funcionais explícitos:** não é um motor de processamento salarial ou de direitos laborais. Não aplica automaticamente cláusulas, níveis de diuturnidade, feriados, faltas remuneradas ou conversões horas/dias. O saldo anual é a configuração de férias menos férias aprovadas em dias, mais/menos ajustes aprovados no ano corrente; não há transporte automático de saldo entre anos. A duração da ausência é introduzida manualmente. Não há catálogo de frota ligado: a matrícula é texto; o condutor é o colaborador da ficha. Chefe de vendas e nível são texto. Não foram criados módulos de formações, multas ou despesas, cujos formulários não foram especificados. O calendário é individual, não um calendário global de toda a equipa.

## Persistência e segurança

Migração aditiva workforce `V4__collaborator_dossiers.sql`, sem modificar colaboradores existentes. A ficha é JSONB com DTOs tipados, validação de campos/limites e auditoria da última alteração. PUT exige a versão lida; um bloqueio transacional e controlo de versão devolvem 409 em caso de edição desatualizada. Não existe histórico completo de revisões.

Endpoints sob `/api/collaborators/{id}`:

- GET/PUT `/dossier`.
- GET/POST `/documents` (POST multipart: title, kind, file).
- GET/DELETE `/documents/{documentId}`.

Os anexos ficam na mesma base de dados PostgreSQL (incluídos no backup), até 1 MiB cada e 100 por colaborador. Tipos PDF/PNG/JPEG são identificados pela assinatura inicial, não pelo nome enviado. Esta verificação **não é análise antivírus nem validação completa do documento**. Download sempre como attachment, `nosniff` e `no-store`; nomes UUID, sem caminhos fornecidos pelo utilizador. Não há URL pública. Todas as consultas de ficheiros incluem o proprietário. Eliminar um anexo é definitivo na aplicação; a recuperação depende de backup. Não registar conteúdo, números de documentos ou valores salariais nos logs.

CSV exporta apenas os registos filtrados, com aspas/escape e proteção contra fórmulas. Os registos por ficha são limitados a 100 contratos, 100 certificados, 500 horários e 500 ausências; não é ainda um arquivo de histórico ilimitado.

## Validação

```powershell
npm run build --prefix frontend
.\scripts\mvn-docker.ps1 -pl services/workforce-service -am test
node scripts/collaborators-e2e.mjs --dossier
```

O E2E utiliza uma conta e um colaborador aleatórios e remove apenas esses registos no final. Verifica gravação e reabertura, anexos privados, conflito de versão, quilometragem inválida, isolamento entre colaboradores e preservação do fluxo Keycloak existente. Requer a imagem workforce atualizada e a migração aplicada. Os testes unitários/web cobrem validação, limites de ficheiro, perfis sem acesso e cabeçalhos de download.

### Resultado local — 01/10/2026

- Build frontend aprovado.
- Reactor workforce/dependências: 42 testes aprovados; quatro testes adicionais de serviço aprovados numa execução seletiva. Treze testes novos da ficha no total, sem falhas.
- Migração V4 aplicada; cópia anterior em `work/runtime/workforce-before-dossier-20261001.dump` (ignorada pelo Git e com dados privados).
- E2E real `--dossier` aprovado: gravação das cinco secções, upload/download com bytes preservados, reabertura com salário persistido, versão antiga 409, km inválidos 422 e proprietário inexistente 404. O teste de segurança web cobre os perfis não administradores; o teste de download com proprietário inexistente não substitui uma matriz completa de isolamento entre dois colaboradores existentes.
- E2E existente de criação de colaborador e conta Keycloak, password, ligação persistida, duplicado e mudança DRIVER → OPERATOR também aprovado. Registos temporários removidos; auditoria JML preservada.
- Capturas desktop/mobile revistas. Relatório final: `work/runtime/collaborator-dossier-e2e-verified.log`.
- Durante a validação corrigiram-se labels de seletores e uma corrida entre carregamentos iniciais duplicados do frontend. As respostas antigas são agora canceladas/ignoradas e não substituem uma edição recente.
- A primeira imagem falhou por ausência de `platform-security` na cache Maven Docker; reconstrução apenas de workforce com `--no-cache` concluída. Não foram limpos volumes nem reiniciados os outros serviços.
