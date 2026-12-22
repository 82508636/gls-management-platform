# Painel operacional

O painel tem as abas Incidências e Tarefas por aceitar. As incidências são apenas a lista de envios cujo estado local é `INCIDENT`; não há formulário de tratamento na aplicação. A GLS ainda não está integrada: não existe sincronização automática de incidentes nem ligação para resolver a ocorrência. Não apresentar um resultado vazio como confirmação de que não existem ocorrências na GLS.

A lista de incidências considera envios até à data selecionada que estejam **atualmente** no estado de incidência. A data exibida é a data do envio, não a data do evento GLS. A lista inclui incidências anteriores ainda abertas. Só utilizadores internos não motoristas podem consultar esta lista; clientes e motoristas são bloqueados no backend.

As tarefas de recolha pendentes anteriores à data selecionada permanecem visíveis e são sublinhadas. Um motorista com conta associada a uma ficha ativa pode aceitar uma tarefa pendente e concluir apenas as suas tarefas atribuídas. A associação é resolvida no servidor a partir do utilizador autenticado, sem aceitar um ID de motorista fornecido pelo cliente. A transação bloqueia o envio e verifica a versão, impedindo aceitação concorrente por dois motoristas. O operador mantém as funções existentes de atribuição e eliminação.

Em Administração → Utilizadores, um administrador pode criar uma conta associada à ficha ou associar uma conta de motorista existente a uma ficha ativa sem conta. Associações duplicadas são rejeitadas. A aplicação não liga contas automaticamente por nome ou email.

As migrações `V31` e `V32` ampliam os estados permitidos de envio e tarefa e não apagam dados. Devem ser executadas pelos procedimentos normais, após cópia de segurança e validação. Os testes de escrita usam a topologia isolada da CI; não executá-los contra bases de trabalho. O estado local e as migrações não comprovam que um envio ou incidência exista na GLS.
