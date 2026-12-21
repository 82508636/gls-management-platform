# Modo leve local

O perfil opcional reduz os limites de memória dos serviços, PostgreSQL, Redis e Keycloak; o arranque dos contentores é sequencial. Mantém as bases persistentes, as portas, a autenticação e as proteções do corte de fornecedores. Não cria nem migra dados e não ativa o corte por si só.

Depois de verificar a migração e as cópias de segurança e de configurar explicitamente o corte segundo o respetivo procedimento, iniciar com `powershell -NoProfile -File scripts/start-local.ps1 -LowMemory -SkipBuild`. O parâmetro `-SkipBuild` pressupõe que as imagens necessárias já existem. Sem ele, o build também pode consumir memória significativa. O modo normal continua disponível sem `-LowMemory`.

Este perfil não garante que o sistema completo caiba num computador com pouca memória livre: os limites são máximos por contentor, não reservas nem uma estimativa do consumo total. Windows, Docker, compilação, frontend, navegador, caches e picos também precisam de memória. Não deve ser usado para efetuar o corte sem antes comprovar a integridade dos dados e executar o circuito completo com uma margem de memória segura. Os testes da CI usam bases temporárias; a medição nesses servidores não equivale à medição neste computador.

No circuito isolado da CI, uma amostra após o teste do envio totalizou aproximadamente 3,2 GiB para os contentores no perfil leve e 3,2 GiB no perfil normal. É uma amostra de ambientes diferentes, com bases de teste em memória, não um pico nem uma previsão exata para as bases persistentes locais. Nesta medição, reduzir os limites pouco diminuiu o consumo efetivo; o perfil não deve ser interpretado como solução suficiente para um computador com apenas 2 GiB livres. O cliente utilizou cerca de 276 MiB dos 320 MiB permitidos e o Keycloak cerca de 487 MiB dos 512 MiB: outras operações ou dados reais podem exigir mais memória. Os testes aprovados não autorizam, por si só, o corte real.

Se ocorrer falta de memória, serviços reiniciarem ou os testes falharem, não declarar a ativação concluída. Preservar os volumes e seguir o procedimento de recuperação do corte; não apagar volumes para recuperar espaço.
