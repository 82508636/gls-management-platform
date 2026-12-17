# Preparação para publicar na Hetzner

## Estado atual

O workflow [Preparar imagens para cloud](../.github/workflows/cloud-release.yml)
prepara **imagens Docker no GitHub Container Registry (GHCR)**. É manual e não
instala nem atualiza a aplicação num servidor Hetzner. O workflow ainda não foi
executado no GitHub; não há servidor, domínio, dados de acesso ou ambiente de
produção configurados nesta preparação.

A instalação na Hetzner continua bloqueada. O script
[`deploy/hetzner/release.sh`](../deploy/hetzner/release.sh) dispõe de uma
verificação preliminar `--check` e rejeita `--apply` intencionalmente; não existe
deploy SSH nem Compose de produção aprovados. Uma validação preliminar não é
garantia de segurança, restauro ou compatibilidade da base de dados.

## Como será preparada uma versão

Após integrar os ficheiros do workflow na `main` e ter uma execução da CI bem
sucedida para o mesmo commit, configurar no GitHub o ambiente `production` com
pelo menos um revisor obrigatório. A disponibilidade das regras depende do plano
e da visibilidade do repositório. O workflow verifica a existência da regra e
exige a aprovação antes de publicar imagens.

Em **Actions → Preparar imagens para cloud → Run workflow**, selecionar `main`
e indicar os valores públicos do ambiente:

- `gateway_url`: URL HTTPS pública da API terminada em `/api`, sem barra final.
- `oidc_authority`: URL HTTPS pública do realm OIDC.
- `oidc_client_id`: identificador público do cliente OIDC, não uma password.

Estes valores ficam incorporados no JavaScript enviado aos navegadores. **Nunca
inserir passwords, tokens ou chaves** nestes campos. Uma imagem construída para
um domínio terá de ser reconstruída para outro. Configurar as origens CORS e os
URIs de redirecionamento OIDC em conformidade antes de utilizar a aplicação.

Após a aprovação, são preparadas dez imagens: frontend, gateway e oito serviços
Java, incluindo o serviço de fornecedores. O manifesto `cloud-release.json`,
guardado como artefacto da execução, identifica o commit e os digests imutáveis.
O mesmo commit pode produzir imagens diferentes conforme a configuração e os
artefactos de base; a tag `sha-*` não garante imutabilidade. Só o manifesto
completo e os respetivos digests devem identificar uma versão validada.

As imagens são publicadas individualmente: uma falha durante a matriz pode
deixar imagens parciais no GHCR. Sem manifesto completo, não são uma versão
pronta para instalar. A configuração de visibilidade e permissões do GHCR tem
de ser revista **antes** da primeira execução: o repositório é público e não se
deve presumir que as imagens serão privadas.

Os artefactos incluem o identificador da tentativa do workflow. Depois de uma
falha, usar uma nova execução manual ou repetir todos os jobs; repetir apenas
os jobs falhados não mistura digests de tentativas diferentes e pode deixar a
geração do manifesto bloqueada.

As imagens destinam-se atualmente a servidores `linux/amd64` (x86-64). Uma VM
ARM requer preparar e validar explicitamente imagens multi-arquitetura.

## O que falta antes de instalar na Hetzner

1. Criar e proteger o servidor e definir domínio, DNS, HTTPS, acesso SSH e
   gestão de segredos, sem os colocar neste repositório nem nesta conversa.
2. Preparar e testar um Compose próprio de produção, rede privada, persistência,
   monitorização e alertas. `compose.dev.yaml`, `compose.test.yaml` e Mailpit
   não são configuração de produção.
3. Configurar o Keycloak para produção; a configuração local usa `start-dev` e
   endereços `localhost`. Rever issuer, certificados, CORS e acesso administrativo.
4. Definir bases isoladas por serviço, backups externos, testes de restauro,
   migrações Flyway e plano de recuperação. Reverter uma imagem não reverte uma
   migração de base de dados.
5. Concluir e validar a reconciliação e o corte do serviço de fornecedores. A
   imagem existe, mas o Compose principal ainda não faz esse corte em produção.
6. Escolher o serviço de e-mail real; Mailpit não entrega mensagens a clientes.
7. Implementar e validar a entrega segura ao servidor, com autenticação e
   verificação da identidade do host, verificações de saúde e procedimento de
   rollback compatível com as migrações.
8. Rever e corrigir os avisos de segurança das dependências de desenvolvimento
   do frontend antes de considerar o ambiente de build pronto para produção.

Para testar apenas os controlos preliminares num servidor já preparado:

```bash
bash deploy/hetzner/release.sh --check cloud-release.json compose.production.yaml production.env
```

O comando lê o ficheiro de ambiente e o Compose sem os imprimir e não inicia nem
altera serviços. Os ficheiros de produção e eventuais credenciais devem permanecer
fora do Git. O script exige `jq`, Docker Compose e referências por digest;
`--apply` mantém-se bloqueado mesmo após `--check` passar.
