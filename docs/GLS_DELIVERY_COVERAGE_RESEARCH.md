# Cobertura GLS: investigação preliminar

Consulta: 12 de novembro de 2026. Âmbito pedido: envios empresariais com origem em Portugal.
Esta investigação não é uma lista de destinos autorizados nem deve ativar serviços, zonas ou preços.

## Fontes públicas da GLS

- [Envios empresariais internacionais GLS Portugal](https://gls-group.com/PT/pt/enviar-encomendas/envio-empresas/envios-internacionais/): descreve EuroBusinessSmallParcel, EuroBusinessParcel, RoyalMailTracked e GlobalExpressParcel, sem fornecer uma lista exaustiva de códigos postais elegíveis por serviço.
- [EuroBusinessParcel Portugal](https://gls-group.com/PT/pt/euro-business-parcel/): descreve cobertura europeia empresarial; não lista integralmente os códigos postais elegíveis.
- [GlobalExpressParcel Portugal](https://gls-group.com/PT/pt/GlobalExpressParcel/): anuncia mais de 165 países; não enumera nessa página todos os países ou códigos postais cobertos.
- [GLS Portugal: envios particulares](https://gls-group.com/PT/pt/enviar-encomendas/envios-particulares/): apresenta zonas Euro I–IV e uma tabela de destinos; estas informações referem-se à oferta para particulares/pequenos volumes e não comprovam as condições de um contrato empresarial.
- [Rede GLS](https://gls-group.com/GROUP/en/about-us/our-network/): apresenta países da rede e parceiros, que não constituem necessariamente uma matriz de destinos elegíveis a partir de Portugal para cada serviço.
- [Termos GLS Portugal](https://gls-group.com/PT/pt/termos-condicoes/): incluem regras de serviços diferentes, restrições e prevalência das condições individualmente contratadas. Não combinar regras de produtos diferentes numa lista geral de cobertura.

## Referência de códigos postais

O [GeoNames](https://www.geonames.org/export/) publica ficheiros postais por país com licença de atribuição. Um código nessa referência não prova que a GLS o sirva; os ficheiros podem ser incompletos, apresentar granularidade parcial ou desatualização. Países podem usar códigos alfanuméricos, códigos parciais ou não ter código postal. A precisão e a licença devem ser verificadas por origem/país.

Atualmente `postal_code_reference` e `scripts/import-postal-reference.ps1` apenas suportam PT e ES. O importador substitui os dados GeoNames desses países em conjunto; não executar uma versão alargada sobre dados de trabalho sem garantir que preserve os restantes países e sem testar a operação em base isolada. O modo estrito de validação encontra-se desligado por defeito.

Em 13 de novembro de 2026 foram importadas referências GeoNames para 32 outros países/territórios na tabela separada `european_postal_reference`: AL, AT, BE, BG, CH, CY, CZ, DE, DK, EE, FI, FO, FR, GB, HR, HU, IE, IT, LT, LU, LV, MK, MT, NL, NO, PL, RO, RS, SE, SI, SK e TR. Todos os registos têm cobertura `UNVERIFIED` e âmbito `PARTIAL_OR_UNKNOWN`, e não estão ligados a zonas, serviços ou tarifas. Não são uma lista completa nem uma indicação de que a GLS cubra cada destino. Para BA, GR e ME, o ficheiro por país do GeoNames devolveu 404; faltam fontes alternativas. A amostra de GB, IE e NL inclui códigos parciais. A referência PT/ES permanece intacta na tabela original.

A importação por país é reproduzível com `scripts/import-european-postal-reference.ps1`; preserva os outros países e não modifica a tabela PT/ES. A licença da fonte exige atribuição: dados GeoNames, Creative Commons Attribution 4.0, https://www.geonames.org/ e https://creativecommons.org/licenses/by/4.0/. Está ainda por implementar a consulta paginada no frontend e a confirmação de cobertura por produto.

### Fontes alternativas pesquisadas em 13 de novembro de 2026

- Grécia: 1 041 códigos da referência de pontos postais Eurostat GISCO 2025 foram importados em `european_postal_reference` com cobertura não verificada. O conjunto pode omitir códigos, nomeadamente códigos não geográficos. Atribuição exigida: © União Europeia – GISCO, conjunto de pontos postais, [CC BY-SA 4.0](https://ec.europa.eu/eurostat/web/gisco/geodata/administrative-units/postal-codes).
- Países Baixos: a mesma fonte disponibilizou 464 890 códigos completos num teste isolado. Não foram importados na base de trabalho: o teste excedeu o limite inicial de memória da base temporária e exigiu 512 MiB; a base de trabalho tem um limite de 192 MiB. O script `scripts/import-gisco-nl-gr.mjs` está preparado, mas a importação real precisa de uma estratégia de capacidade validada. A referência parcial GeoNames existente foi preservada.
- Reino Unido: os 3 002 códigos GeoNames importados são prefixos, não códigos completos. O [ONS Postcode Directory](https://www.ons.gov.uk/methodology/geography/geographicalproducts/postcodeproducts) tem dados completos e distingue códigos ativos de terminados. Os códigos da Irlanda do Norte têm condições específicas de licença comercial; não os importar automaticamente sem verificar os direitos aplicáveis. A importação do ONS ainda não está implementada.
- Bósnia e Herzegovina e Montenegro: os ficheiros GeoNames não estavam disponíveis. Foram identificadas fontes postais de pontos/estações, mas não foi confirmada uma lista nacional completa com licença adequada. Não foram importados dados presumidos.

## Informação necessária antes de ativar cobertura

1. Identificar os produtos GLS efetivamente contratados e a origem/agência associada.
2. Obter da GLS a matriz atual de países e códigos/prefixos abrangidos, exclusões, ilhas e eventuais restrições por produto/contrato. Um ficheiro de master data ou especificação oficial do contrato seria adequado.
3. Para cada país, verificar formato, cobertura, atualização, licença e limitações da fonte postal. Tratar códigos postais e a elegibilidade GLS como dados distintos.
4. Importar e rever os dados num ambiente isolado, sem substituir zonas, preços ou tabelas em produção; só ativar destinos confirmados depois de testar a seleção do serviço e a aplicação do preço.
