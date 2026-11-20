# US07 — Peso faturável

## Regra implementada

- Em Serviços → editar → Peso faturável, o administrador pode definir um divisor volumétrico em cm³/kg. Vazio significa não calcular peso volumétrico; não existe fator automático.
- Por linha de mercadoria, peso e dimensões são por unidade. A quantidade multiplica o peso líquido e o volume. O m³ apresentado na linha já inclui a quantidade.
- Volume = C × L × A × quantidade / 1 000 000, em m³. Peso volumétrico = soma dos volumes em cm³ / divisor do serviço.
- Exemplo: 42 × 30 × 6 cm = 0,007560 m³; divisor 6000 → 1,26 kg. Duas unidades → 0,015120 m³ e 2,52 kg.
- Peso faturável = maior entre o peso líquido total e o volumétrico total (não soma dos máximos por volume).
- Sem dimensões, utiliza-se peso líquido. Se o serviço exigir dimensões ou tiver limites dimensionais por embalagem, é obrigatório fornecê-las para validar esses limites. Dimensões parcialmente preenchidas são inválidas.
- Arredondamento comercial só existe quando se configura explicitamente um incremento em kg; nesse caso é por excesso para o múltiplo desse incremento. Vazio não arredonda.
- A seleção do escalão e o cálculo dos passos adicionais usam frações exatas: divisões periódicas não são previamente arredondadas para escolher um preço. A representação decimal no JSON usa DECIMAL128; não é um incremento comercial.

## Validação e persistência

- O backend recalcula, consulta as regras atuais do serviço e valida quantidades, peso por unidade, totais, dimensões, tipo de embalagem e limites por volume/totais. Não aceita totais que contradigam as linhas.
- Peso total mínimo/máximo refere-se ao peso líquido total; limites C+L+A referem-se à soma das três dimensões por unidade, conforme a configuração existente.
- O frontend apresenta peso líquido, volumétrico e faturável. Ao editar mercadoria/serviço/destino, invalida o cálculo anterior e solicita novo cálculo ao backend.
- O POST de pré-visualização de preços é apenas leitura, com recuperação automática de comunicação e cancelamento; não é registado como uma escrita pendente. As permissões da API permanecem ativas.
- A API de criação de envios envia as linhas ao mesmo cálculo antes de qualquer gravação. O envio guarda os três pesos, as linhas usadas e os valores cotados. As colunas de peso deixam de impor arredondamento implícito a três decimais. Envios antigos não são recalculados.
- Os campos dimensionais antigos continuam aceites para volumes idênticos quando o peso por unidade pode ser representado exatamente; para mercadoria heterogénea ou divisões periódicas deve usar-se `pieces`.

## Limite já existente, fora da US07

O formulário expandido de criação continua com Gravar desativado: a persistência completa de despesas, motorista, viatura e notificações permanece pendente. A US07 implementa o cálculo nesse formulário e a validação/persistência dos pesos na API existente, sem descartar silenciosamente os outros campos.

## Verificação

- `ShipmentWeightTest`: exemplo, quantidades, máximos totais, ausência de dimensões/fator, arredondamento explícito, dados inválidos, limites e fronteiras exatas de escalões.
- `ServiceWeightQuoteTest`: consulta HTTP das regras + tabela H2, preço pelo peso faturável e atualização do divisor sem alterar a cotação anterior.
- `RemoteWeightPricingTest`: transporte HTTP das linhas, erros claros e snapshot dos pesos no envio.
- Regressões de permissões, serviço, destino final e gravação de envios.
- `node scripts/us07-browser-check.mjs`: componentes reais, API simulada; exemplo, quantidade, peso líquido maior, fallback, erros e revalidação de destino.
- Build TypeScript/Vite. Não confundir o teste do navegador com um E2E integral do gateway/SSO.

## Estado de entrega — 15/10/2026

### Retoma da verificação

- Docker recuperado com arranque normal, sem apagar o socket, volumes ou dados.
- Nova ronda Java concluída: 32 testes, zero falhas/erros (9 catálogo, 6 permissões de preços, 8 cálculo, 1 cotação HTTP, 1 integração HTTP de envios, 7 gravação/validação de envios).
- Build frontend, teste de entradas de mercadoria e regressão de recuperação de sessão passaram novamente.
- As três imagens (catálogo, preços e envios) foram construídas sequencialmente e instaladas com sucesso. Todos os serviços principais ficaram saudáveis; gateway `/readyz` e frontend `http://localhost:5173` disponíveis.
- Migrações confirmadas diretamente no histórico Flyway: catálogo V7 e envios V5, ambas com sucesso.
- Teste do navegador repetido após iniciar o frontend: passou. A primeira tentativa desta retoma falhou porque o frontend ainda não estava ativo. O teste utiliza componentes reais com API simulada, não constitui E2E integral de SSO/gateway.

### Histórico do bloqueio anterior (resolvido)

- Build frontend, navegador US07, `us07-weight-input-check.mjs` e `auth-recovery-check.mjs`: passaram.
- A primeira ronda Java passou em 14/10. A segunda ronda, incluindo os novos testes HTTP `ServiceWeightQuoteTest`, `RemoteWeightPricingTest` e o novo caso de quantidade fracionária, foi interrompida: a VM Docker esgotou os 3,7 GiB de memória e 1 GiB de swap. Não considerar esses últimos testes aprovados.
- Na tentativa anterior, a instalação das imagens e migrações ficou pendente; foi concluída na retoma acima. Os Dockerfiles de catálogo, preços e envios limitam a heap Maven da compilação a 256 MiB e os processadores ativos a 2. Compilar sequencialmente.
- A recuperação do Docker encontrou um segundo problema: socket temporário `C:\Users\anaba\AppData\Local\docker-secrets-engine\engine.sock` (0 bytes, reparse point) inacessível. O log do Docker identifica esse caminho como causa da falha de arranque. A remoção desse socket pelo agente foi bloqueada pelo ambiente. Não foi apagado nenhum volume ou registo, nem executado factory reset.
- Recuperação concluída: testes com memória limitada, construção sequencial, arranque e verificação das migrações. Não executar testes e builds Java em paralelo neste ambiente.

Comando de testes utilizado (PowerShell, na raiz do projeto):

```powershell
docker run --rm --memory=640m --memory-swap=768m -e 'MAVEN_OPTS=-Xmx192m -XX:ActiveProcessorCount=2' --mount 'type=bind,source=C:\Users\anaba\Documents\ChatGPT\LTFT comand center\gls-management-platform,target=/workspace' --mount type=volume,source=ltft-maven-cache,target=/root/.m2 -w /workspace maven:3.9.11-eclipse-temurin-21 mvn -q -pl services/pricing-service,services/shipment-service,services/catalog-service -am test '-DargLine=-Xmx192m -XX:ActiveProcessorCount=2' '-Dtest=ShipmentWeightTest,ServiceWeightQuoteTest,RemoteWeightPricingTest,CustomerPricingSecurityTest,ShipmentServiceTest,OperationalServiceServiceTest' '-Dsurefire.failIfNoSpecifiedTests=false'
```
