# US02 — Sessão e página após refresh

Validada em 2026-10-09 no frontend local e Keycloak real.

- Uma sessão SSO válida é recuperada por Authorization Code + PKCE, sem guardar tokens no armazenamento do navegador.
- O caminho, os parâmetros de pesquisa e a âncora são preservados no retorno da autenticação. O destino de retorno fica limitado à mesma origem.
- O bootstrap apresenta «A recuperar sessão…» até concluir a recuperação, sem renderizar o login entretanto.
- Uma sessão SSO expirada/revogada apresenta Login, conservando o endereço pretendido. Falhas técnicas de recuperação não são tratadas como sessão inválida.
- Terminar sessão limpa imediatamente os tokens e desmonta as páginas protegidas. O marcador de logout permanece nesta aba até o utilizador escolher Login, mesmo se o fornecedor de autenticação estiver indisponível. Os controlos de autorização do backend mantêm-se ativos.
- Parâmetros de negócio `code` e `error` em páginas internas não são confundidos com o callback OIDC.

## Verificações

- `node scripts/us02-auth-contract-check.mjs`: retorno seguro, state do callback, sessão expirada, parâmetros de negócio e logout persistente.
- `node scripts/us02-session-check.mjs`: Chrome real, login e refresh com caminho/query/hash; troca de código suspensa para verificar o indicador e ausência de Login; revogação SSO; logout pelo botão real com fornecedor indisponível e duas novas visitas à página protegida.
- Regressão: `auth-recovery-check.mjs`, `read-recovery-check.mjs`, `write-recovery-check.mjs`; build TypeScript/Vite.

O teste de integração cria apenas um utilizador temporário próprio e remove-o no fim. Não cria nem altera dados comerciais. O marcador de logout é por aba; a gestão global de sessões continua a pertencer ao Keycloak.
