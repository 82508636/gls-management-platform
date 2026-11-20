# US01 — concluída e validada

Validação concluída em 2026-10-09. Frontend e serviços locais operacionais.

## Critérios de aceitação

| Critério | Resultado |
| --- | --- |
| Listas principais carregam com sessão válida | Confirmado em integração real: clientes, destinatários, fornecedores, Pickup, colaboradores, preços, serviços, grupos, zonas e envios. |
| Recuperação automática, sem botão de repetir falhas transitórias | Implementada com esperas progressivas e aviso de recuperação. Testada no navegador em 11 páginas, incluindo administração de utilizadores. |
| Falha temporária não apaga os dados apresentados | Verificado no navegador durante atualização de listas. Carregamento inicial não apresenta um falso estado vazio. |
| Repetir uma operação não duplica registos | Reserva persistente por chave/utilizador em todos os serviços. Testados concorrência, resposta perdida, consulta de resultado e reinício real do serviço, confirmando exatamente uma linha na base. |
| Permissões permanecem ativas | Autenticação e autorização precedem consulta/reprodução. Testes reais recusaram acesso anónimo e reprodução após revogar o perfil autorizado. |
| Refresh mantém sessão e página | Confirmado no navegador com SSO real. |
| Pedidos antigos não continuam após sair | Cancelamento por navegação/desmontagem e invalidação de sessão; testes de navegador e contratos aprovados. |

## Verificações aprovadas

- `mvn test`: bateria dos módulos de backend concluída sem falhas.
- `OperationFilterTest`: sete testes de reserva, concorrência, reinício/reprodução, isolamento, permissões, falha da base e retenção.
- `AccessDecisionReadinessTest`: quatro testes, incluindo recuperação automática sem marcar saúde UP antes de validar.
- `node scripts/read-recovery-check.mjs`: inclui quebra da ligação durante leitura do corpo.
- `node scripts/auth-recovery-check.mjs`: renovação concorrente, falha transitória, invalidação e resposta tardia.
- `node scripts/write-recovery-check.mjs`: resposta perdida, cliques concorrentes, refresh, bloqueio de conteúdo alterado, multipart e cancelamento da sessão.
- `node scripts/us01-browser-check.mjs`: 11 páginas, recuperação, dados anteriores, desmontagem e erro de permissão.
- `node scripts/us01-integration-check.mjs`: stack real, SSO/refresh, perda da resposta, reinício Pickup, contagem SQL, dez listas e revogação de acesso.
- `npm run build --prefix frontend`: aprovado após as alterações finais.
- Gateway, Keycloak, Redis, sete serviços e sete bases locais: saudáveis na verificação final.

## Decisões e limites de segurança

Uma operação cujo resultado permaneça desconhecido não é reenviada: fica bloqueada para evitar duplicados. Isto inclui a falha extrema entre o efeito de negócio e a gravação da confirmação. Requer verificação operacional, não uma tentativa cega.

O frontend conserva hashes/chaves por confirmar no sessionStorage durante a sessão do navegador, incluindo refresh. Outros clientes devem conservar a chave da operação. A base conserva a reserva mesmo após reinício. O contrato não transforma duas criações intencionais com chaves diferentes numa única operação.

Não é possível garantir disponibilidade durante uma falha permanente de infraestrutura; nesse caso as leituras continuam em recuperação e os dados anteriores são assinalados como possivelmente desatualizados.

A identidade agora recupera do arranque lento do Keycloak sem encerrar nem desativar validações. Os tetos locais de CPU dos serviços mais limitados foram ajustados, mantendo os limites de memória.

Os pontos e utilizadores temporários criados nestes testes foram removidos. Nenhum registo preexistente foi eliminado ou alterado; as reservas/auditorias técnicas seguem a retenção normal.

Detalhes e reprodução: [contrato da US01](US01_OPERATION_CONTRACT.md).
