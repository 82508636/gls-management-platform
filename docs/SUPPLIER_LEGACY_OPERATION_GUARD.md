# Proteção de operações antigas sem copiar reservas

## Estado

Implementação inicial local em validação. O corte para fornecedores vazios continua
desligado; não transportar nem apagar reservas, dados de fornecedores ou
respostas antigas. As zonas permanecem na base do catálogo.

A implementação local conservadora consulta, com o token do próprio utilizador,
apenas se a chave está reservada no catálogo. Uma chave antiga devolve `UNKNOWN`
sem reproduzir o conteúdo anterior; indisponibilidade, resposta inesperada ou
falta de autorização bloqueiam a escrita. O catálogo só disponibiliza essa
consulta quando o bloqueio das antigas escritas de fornecedores está ativo.
O endereço aceite atualmente é o nome interno da rede Docker local; a solução
não é configuração de produção e exige canal interno protegido para cloud.

Em ambiente isolado, passaram testes de reserva antiga, chave nova e repetição,
e indisponibilidade do catálogo. O ensaio completo de envio com a proteção ligada
falhou por timeout na pesquisa de clientes com menos de 500 MB de memória livre;
não foi comprovado que a proteção tenha causado a demora. Não ativar o corte
até validar o circuito integrado, a janela de manutenção e a reversão.

## Problema confirmado no código

`frontend/src/writeRecovery.ts` consulta o estado depois de uma resposta
incerta. Se receber `ABSENT`, volta a enviar o pedido com a mesma chave. Uma
base nova, consultada isoladamente, pode responder `ABSENT` a uma operação que
já foi executada no catálogo. Isso pode voltar a executar uma gravação.

O livro antigo contém reservas de mais do que um domínio. `OperationFilter`
identifica cada reserva pelo utilizador e pela chave, e compara ainda um resumo
do método, caminho, parâmetros, tipo e conteúdo do pedido, bem como um resumo
das permissões. Consultar apenas a chave ou apenas o utilizador não preserva o
contrato. Os corpos de respostas podem conter informação sensível.

## Condições mínimas de uma solução

- Para cada escrita com chave no novo serviço, verificar também o livro antigo
  antes de permitir uma nova execução, incluindo pedidos diretos e consultas de
  estado; não depender apenas do comportamento do frontend.
- Autenticar e autorizar o utilizador antes de revelar qualquer estado ou
  resposta, aplicando as mesmas regras da operação original. Não expor uma API
  pública que permita enumerar chaves, utilizadores ou respostas.
- Preservar a comparação do método, URI, parâmetros, tipo de conteúdo, corpo e
  permissões. A reescrita dos caminhos no gateway e os pedidos multipart têm de
  ser tratados explicitamente; se a equivalência não puder ser demonstrada,
  bloquear a operação em vez de a executar.
- Em caso de reserva antiga, responder de acordo com o contrato de replay,
  conflito e permissões. Só considerar uma chave ausente após confirmação
  inequívoca na origem e no destino. Se a origem estiver indisponível, expirar
  o prazo ou devolver uma resposta inválida, falhar em segurança sem gravar.
- Garantir que o catálogo deixa de aceitar escritas de fornecedores antes do
  corte e durante a verificação, incluindo chamadas diretas internas; caso
  contrário, uma operação antiga pode aparecer depois da consulta. Garantir
  reservas atómicas no destino para pedidos concorrentes.
- Não registar tokens, corpos, chaves ou respostas pessoais em logs. Definir o
  canal interno autenticado e as regras de acesso antes da implementação.

## Validação necessária

Testar em bases isoladas: reserva antiga concluída, expirada e desconhecida;
chave realmente nova; utilizador ou permissões diferentes; conteúdo ou URI
diferentes; multipart; respostas perdidas; indisponibilidade, timeout e resposta
inválida da origem; pedidos simultâneos; corrida com o corte; e ausência de
fugas de dados. Testar depois o envio completo com fornecedores vazios e taxas
no catálogo. Só após estes testes e um plano de reversão pode ser decidido o
encaminhamento real.
