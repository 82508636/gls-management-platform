# Integração contínua e futura publicação

Este guia descreve a verificação automática do repositório e o que falta decidir
antes de publicar a aplicação num servidor. A pipeline não faz, por si só, uma
publicação em produção nem altera bases de dados de trabalho.

## Integração contínua (CI)

O repositório utiliza GitHub Actions; os passos e condições efetivamente em
vigor encontram-se em [`.github/workflows/ci.yml`](../.github/workflows/ci.yml).
Um `push` ou um pedido de integração (*pull request*) desencadeia verificações
no GitHub. Estas trabalham sobre o código do commit submetido, não sobre
alterações locais ainda por submeter.

As verificações incluem, conforme o workflow:

- Compilação e testes Maven com Java 21 para os módulos do projeto.
- Instalação reproduzível do frontend com `npm ci`, seguida de TypeScript e
  build Vite, e teste específico das rotas de API do frontend. Atualmente o
  `package.json` não define comandos gerais de testes ou lint; estas verificações
  não provam que todas as views funcionam.
- Testes de contratos e segurança e verificações de observabilidade.
- Testes de integração com contentores e bases de dados de teste isoladas.

O job `notification-integration` executa o teste de notificações com PostgreSQL,
RabbitMQ e Mailpit isolados, depois do job `unit-and-build`. Localmente, este
teste é opt-in: consulte [TESTES_NOTIFICACOES.md](TESTES_NOTIFICACOES.md). O
Mailpit não envia e-mails reais.

No GitHub, abra **Actions**, escolha a execução e consulte o resultado de cada
job e os seus logs. Um job falhado é diferente de um teste não executado ou
ignorado; verifique também os resumos e relatórios disponibilizados. A existência
de um workflow no disco não prova que foi executado no GitHub: as alterações têm
de estar no repositório e as permissões de Actions devem permitir a execução.

## Verificações locais

Na raiz do projeto, com JDK 21, Maven, Node.js 22 e npm instalados:

```powershell
mvn --batch-mode clean test
```

```powershell
Set-Location frontend
npm ci
npm run build
Set-Location ..
```

Os testes que dependem de Docker devem usar apenas a configuração de teste e
dados fictícios; não aponte testes de escrita para a base de trabalho. Os testes
com a plataforma completa consomem recursos e podem necessitar de uma pausa
controlada da aplicação local. Consulte os procedimentos de isolamento do
projeto antes de os executar e mantenha separados nomes, portas e volumes dos
ambientes de teste e trabalho.

## Regras recomendadas no GitHub

Depois de a pipeline estar executada com sucesso no repositório remoto:

1. Trabalhar em branches e abrir pull requests para a branch principal.
2. Configurar a proteção da branch para exigir os checks de CI pretendidos e,
   se aplicável, revisão humana. As opções disponíveis dependem do plano e das
   permissões do repositório.
3. Manter `GITHUB_TOKEN` com permissões mínimas e não disponibilizar segredos a
   código não confiável, nomeadamente pull requests de forks.
4. Não gravar credenciais, chaves privadas ou dados reais de clientes no Git.
   Resultados de testes e logs também devem evitar dados pessoais e segredos.

## Preparação de publicação na cloud

Está preparada uma etapa manual para construir imagens, após a CI do mesmo
commit e aprovação no GitHub. Essa etapa publica imagens no registo GHCR, não
instala a aplicação na Hetzner. Consulte [CLOUD_HETZNER.md](CLOUD_HETZNER.md)
para detalhes, configuração necessária e limitações.

## Publicação contínua (CD): ainda por concluir

Uma pipeline de deploy exige uma decisão explícita sobre fornecedor cloud,
servidor ou serviço de execução, domínios, ambientes e forma de autenticação.
Não está configurado aqui qualquer destino nem credencial de produção.

Antes de ativar deploy automático, preparar e testar:

- Build versionado das imagens e um registo privado ou de acesso controlado.
- Ambiente de testes separado de produção, respetivas variáveis e segredos.
- Aprovação para produção e permissões de deploy de âmbito mínimo.
- Configuração de HTTPS, redes privadas, monitorização e alertas.
- Migrações Flyway controladas, backups consistentes e ensaio de restauro.
- Verificação de saúde após a publicação e plano de recuperação. Reverter uma
  imagem não reverte automaticamente uma migração de base de dados; as
  migrações têm de ser compatíveis com a estratégia de recuperação.
- Inclusão e validação de todos os serviços necessários, incluindo fornecedores,
  e dos seus dados persistentes. Uma VM única não oferece alta disponibilidade.

Os segredos devem ser configurados no gestor de segredos do destino ou nas
funcionalidades seguras da plataforma de CI; nunca no ficheiro do workflow ou no
histórico Git. A escolha do fornecedor de e-mail em produção é independente do
ambiente local com Mailpit.
