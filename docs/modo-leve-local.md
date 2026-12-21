# Modo leve local

O perfil opcional reduz os limites de memória dos serviços, PostgreSQL, Redis e Keycloak; o arranque dos contentores é sequencial. Mantém as bases persistentes, as portas, a autenticação e as proteções do corte de fornecedores. Não cria nem migra dados e não ativa o corte por si só.

Depois de o corte ter sido concluído e validado, iniciar com `powershell -NoProfile -File scripts/start-local.ps1 -LowMemory -SkipBuild`. O parâmetro `-SkipBuild` pressupõe que as imagens necessárias já existem. Sem ele, o build também pode consumir memória significativa. O modo normal continua disponível sem `-LowMemory`.

Este perfil não garante que o sistema completo caiba num computador com pouca memória livre: os limites são máximos por contentor, não reservas nem uma estimativa do consumo total. Windows, Docker, compilação, frontend, navegador, caches e picos também precisam de memória. Não deve ser usado para efetuar o corte sem antes comprovar a integridade dos dados e executar o circuito completo com uma margem de memória segura. Os testes da CI usam bases temporárias; a medição nesses servidores não equivale à medição neste computador.

Se ocorrer falta de memória, serviços reiniciarem ou os testes falharem, não declarar a ativação concluída. Preservar os volumes e seguir o procedimento de recuperação do corte; não apagar volumes para recuperar espaço.
