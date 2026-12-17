# Mapa inicial — criação de envio na GLS

## Mapa confirmado nos ficheiros recebidos

Fontes: `WebServices_EN.zip`, em `s-WS-Shipments`: `GLS-DOC_Shipment_English-IN.xml`, `GLS-DOC_Shipment_English-OUT.xml`, exemplos Basic IN/OUT e manual `EN-GLS-iClientes (WS-Shipments_InsercionyTracking).docx`. Os exemplos são históricos; confirmar com a GLS a versão e o contrato atuais antes de implementar. Caminhos GLS abaixo são relativos a `Servicios/Envio`, salvo indicação contrária.

**Bloqueio importante para origem portuguesa:** o XML de documentação diz que `Remite/Pais` é sempre `34` (Espanha) e exige CP espanhol de cinco dígitos. O exemplo PHP também usa origem espanhola. Isto não prova que o contrato para origem em Portugal esteja coberto. É indispensável obter confirmação e especificação portuguesa da GLS antes de ativar esta integração.

| Informação | Campo LTFT | Campo GLS | Regra identificada ou decisão pendente |
|---|---|---|---|
| Conta GLS | Configuração a criar | `Servicios/@uidcliente` | Credencial da conta GLS; não é `customerId`. O manual indica credencial própria de produção. |
| Data envio | `shipmentDate` | `Fecha` | Obrigatório; `DD/MM/AAAA`, não anterior ao dia atual segundo a documentação. Confirmar fuso e regras atuais. |
| Serviço | `routeCode` | `Servicio` e `Horario` | Obrigatórios conforme XML, mas o próprio XML indica horário vazio para serviço 74. Requer tabela de correspondência aprovada por contrato; não copiar códigos internos. |
| Número de volumes | `parcelCount` | `Bultos` | Obrigatório; maior que zero. A resposta documenta limite de um volume para EuroBusiness, sujeito a confirmação atual. |
| Peso | `actualWeightKg` | `Peso` | Obrigatório em kg; XML refere limite de 31,5 kg para EuroBusiness. Confirmar se total ou por volume para cada serviço. |
| Volume | Dimensões disponíveis | `Volumen` | Opcional, em m³; só calcular com dimensões e quantidades confiáveis. |
| Previsão de entrega | `dueDate` / `formDetails.deliveryDate` | `FechaPrevistaEntrega` | Opcional; fonte e formato a confirmar. |
| Referência | `formDetails.reference` | `Referencias/Referencia[@tipo='C']` | Única, até 15 caracteres; alternativa tipo `0` até 10 dígitos. XML recomenda C e afirma que uma das duas é obrigatória. Não truncar automaticamente. |
| Segunda referência | `formDetails.reference2` | Não confirmado | O tipo `0` tem regras próprias; não assumir correspondência direta. |
| Porte | `formDetails.postage` | `Portes` | Opcional; `P` pré-pago, `D` portes devidos. A regra interna `CLIENT` não prova equivalência contratual. |
| Cobrança | `feeInputs.codAmount` | `Importes/Reembolso` | Opcional; exemplo usa vírgula decimal. XML descreve quando `Portes=P`; resposta documenta restrição para EuroBusiness. Confirmar precisão, moeda e serviço. |
| Retorno | `formDetails.returnShipment` | `Retorno` | Possível correspondência apenas: GLS descreve SWAP (0, 1, 2), não necessariamente uma devolução comum. Confirmar significado. |
| Sem recolha | `formDetails.noPickup` | Não confirmado | Não presumir que é um campo de inserção; confirmar origem e fluxo operacional. |

### Origem e destino

| Informação | Campo LTFT | Campo GLS | Regra identificada ou decisão pendente |
|---|---|---|---|
| Nome de origem | `formDetails.pickup.designation` | `Remite/Nombre` | Obrigatório; até 80 caracteres. Fonte quando `noPickup=true` por definir. |
| Morada de origem | `formDetails.pickup.address` | `Remite/Direccion` | Obrigatório; até 80 caracteres. Validar, não truncar silenciosamente. |
| Localidade de origem | `formDetails.pickup.locality` | `Remite/Poblacion` | Obrigatório. |
| País e CP de origem | `formDetails.pickup.country`, `.postalCode` | `Remite/Pais`, `Remite/CP` | Obrigatórios; documentação recebida restringe origem a Espanha. Origem PT necessita confirmação GLS. |
| Telefone de origem | `formDetails.pickup.phone` | `Remite/Telefono` ou `Remite/Movil` | XML indica formato `00` + indicativo + número e requisitos condicionais para serviços 74/76. Confirmar se exige um ou ambos. |
| Contacto origem | `formDetails.pickup.contactName` | Não identificado | Não foi identificado campo equivalente no remetente. |
| NIF origem | `formDetails.pickup.taxNumber` | `Remite/NIF` | Opcional no XML. |
| Nome destino | `recipient.designation` | `Destinatario/Nombre` | Obrigatório; até 80 caracteres. |
| Contacto destino | `recipient.contactName` | `Destinatario/ATT` | Opcional; até 255 caracteres. |
| Morada destino | `recipient.address` | `Destinatario/Direccion` | Obrigatório; até 80 caracteres. Validar, não truncar silenciosamente. |
| Localidade destino | `recipient.locality` | `Destinatario/Poblacion` | Obrigatório. |
| País destino | `recipient.country` | `Destinatario/Pais` | Obrigatório. XML menciona códigos numéricos e ISO para o serviço 74; confirmar por serviço. |
| CP destino | `recipient.postalCode` | `Destinatario/CP` | Obrigatório; XML exemplifica `9999-999` para Portugal e cinco dígitos para Espanha. |
| Telefone e telemóvel | `recipient.phone`, `recipient.mobile` | `Destinatario/Telefono`, `Destinatario/Movil` | Regras condicionais 74/76; documentação menciona ambos, erros referem telemóvel. Confirmar obrigatoriedade exata e normalização internacional. |
| E-mail destino | `recipient.email` | `Destinatario/Email` | Até 200 caracteres; obrigatório para 74/76 segundo XML. |
| NIF destino | `formDetails.deliveryTaxNumber` | `Destinatario/NIF` | Opcional em geral; pode ser obrigatório para serviços específicos. |
| Instruções entrega | `formDetails.deliveryNotes` | `Destinatario/Observaciones` | Opcional; até 80 caracteres. Não enviar notas internas. |
| Ponto ParcelShop | Não identificado no pedido de envio | `Destinatario/Codigo` | Obrigatório quando `Horario=19`; código do ponto, não código do destinatário LTFT. |
| Alfândega | Sem campo identificado | `Aduanas/Incoterm` | XML indica obrigatoriedade para EuroBusiness fora da UE; lista e valores históricos, confirmar contrato e requisitos atuais. |

### Resposta e ligação

| Informação GLS | Campo de resposta | Utilização |
|---|---|---|
| Resultado | `Envio/Resultado/@return` | `0` indica inserção; outros valores representam erros ou avisos. HTTP 200 não basta para concluir sucesso. |
| Identificadores | `Envio/@uid`, `@codexp`, `@codbarras` | Guardar associação ao envio LTFT; `codexp` pode não surgir no exemplo básico. Código de barras é base da expedição, não assumir etiqueta completa. |
| Referências internacionais | `Envio/Referencias/Referencia[@tipo='N' ou @tipo='G']` | Documentadas para EuroBusiness; disponibilidade depende do serviço. |
| Agência de destino | `Envio/PlazaDestino` | Pode ser solicitada em `DevuelveAdicionales/PlazaDestino`; é a GLS que determina o encaminhamento. |
| Etiquetas | `Envio/Etiquetas/Etiqueta` | Podem ser pedidas na inserção em `DevuelveAdicionales/Etiqueta` ou através de `EtiquetaEnvio`; dados em base64. Confirmar formatos por serviço. |

O manual descreve SOAP `GrabaServicios`, com `docIn` contendo `Servicios`, e recomenda enviar uma expedição de cada vez (máximo 20 por eficiência). Os exemplos são antigos e apresentam diferenças de URL e detalhes de transporte; confirmar endpoint, ambiente, protocolo e WSDL com a GLS. O exemplo PHP desativa a verificação TLS: **não reproduzir esse comportamento**. O identificador de teste mostrado na documentação não é credencial de produção.

Regras de segurança: guardar uma referência única estável sem truncagem; uma resposta de timeout deixa a criação incerta, por isso consultar/reconciliar antes de repetir. Os erros documentam duplicação de referência, mas não garantem idempotência. Não efetuar chamadas nem alterar dados reais nesta fase.

## Levantamento preliminar anterior (substituído pelo mapa acima)

Levantamento inicial dos dados que a aplicação recebe ao criar um envio e da
informação que poderá ser necessária para registar uma expedição na GLS. Os
nomes exatos dos campos GLS, obrigatoriedade, formatos, limites e conversões
estão **por confirmar na documentação contratual e nos exemplos GLS**. Não
usar este mapa como especificação executável nem presumir cobertura ou serviços.

Os anexos foram disponibilizados novamente em `WebServices_EN.zip`. A secção
seguinte preserva o levantamento anterior e não substitui o mapa confirmado acima.

Fontes internas: `services/shipment-service/src/main/java/pt/glsmanagement/platform/shipment/ShipmentRequest.java`,
`ShipmentFormDetails.java` e `RecipientRegistration.java`. Os nomes abaixo são
caminhos no pedido da aplicação, não nomes de campos da GLS.

## Mapa de dados de entrada

| Informação | Campo da aplicação | Possível finalidade na GLS | Campo e regra GLS |
|---|---|---|---|
| Cliente | `customerId` | Identificar o cliente interno e obter os dados relevantes; não assumir que o UUID identifica a conta GLS | Por confirmar; poderá exigir credenciais ou código contratual distinto |
| Serviço | `routeCode` | Escolher o serviço contratado na GLS | Por confirmar; necessita de correspondência explícita entre códigos |
| Data do envio | `shipmentDate` | Data de expedição ou recolha, se aplicável | Por confirmar significado, formato e fuso |
| Data prevista | `dueDate`, `formDetails.deliveryDate` | Data desejada ou prevista de entrega | Por confirmar se é suportada e qual das datas utilizar |
| Referências | `formDetails.reference`, `formDetails.reference2` | Referências para identificar o envio | Por confirmar campos, limites e unicidade |
| Nome de recolha | `formDetails.pickup.designation` | Remetente/local de recolha | Por confirmar; depende também de `noPickup` |
| Contacto de recolha | `formDetails.pickup.contactName`, `.phone` | Pessoa e telefone de origem | Por confirmar |
| Morada de recolha | `formDetails.pickup.address`, `.postalCode`, `.locality`, `.country` | Endereço de origem | Por confirmar formato do país e do código postal |
| NIF da recolha | `formDetails.pickup.taxNumber` | Identificação fiscal de origem | Por confirmar necessidade e regras |
| Sem recolha | `formDetails.noPickup` | Distinguir entrega em agência de recolha | Por confirmar representação e origem a usar quando não há recolha |
| Destinatário | `recipient.designation`, `.contactName` | Nome e pessoa de contacto | Por confirmar campos e limites |
| Endereço de destino | `recipient.address`, `.postalCode`, `.locality`, `.country` | Endereço de entrega | Por confirmar formato, validação e separação da morada |
| Contactos do destinatário | `recipient.email`, `.phone`, `.mobile` | Contacto e eventuais avisos da transportadora | Por confirmar canais e consentimentos |
| NIF de destino | `formDetails.deliveryTaxNumber` | Identificação fiscal do destinatário | Por confirmar; especialmente para alfândega |
| Número de volumes | `parcelCount` | Quantidade total de volumes | Por confirmar limites e correspondência com volumes individuais |
| Peso total | `actualWeightKg` | Peso do envio | Por confirmar unidade, precisão e se GLS exige peso por volume |
| Dimensões gerais | `lengthCm`, `widthCm`, `heightCm` | Dimensões do envio | Por confirmar unidade e aplicabilidade |
| Volumes e conteúdo | `pieces[].quantity`, `.packageType`, `.weightKg`, `.lengthCm`, `.widthCm`, `.heightCm`; `formDetails.goods[].description` | Identificação, peso, dimensões e conteúdo dos volumes | Por confirmar se os grupos devem ser expandidos por unidade e se tipos são aceites |
| Cobrança | `feeInputs.codAmount` | Valor a cobrar ao destinatário, quando aplicável | Por confirmar serviço, moeda, casas decimais e condições contratuais |
| Devolução | `feeInputs.returnShipment`, `formDetails.returnShipment` | Eventual serviço de retorno | Por confirmar códigos e significado operacional |
| Observações de entrega | `formDetails.deliveryNotes` | Instruções para a entrega | Por confirmar suporte e limite; não enviar notas internas automaticamente |
| Notificação | `formDetails.notificationEmail`, `.notificationPhone` | Eventual notificação pela GLS | Por confirmar relação com os contactos do destinatário e consentimentos |

O formulário guarda também `formDetails.delivery`, cujos dados principais são
verificados pelo serviço contra `recipient`. Para o destino, o adaptador deve
usar uma origem consistente e não criar valores divergentes.

## Dados internos sem correspondência GLS assumida

`pricingPlanId`, `expectedPrice`, `paymentStatus`, despesas, notas internas,
motorista, matrícula, quilómetros e centro operacional são dados da aplicação.
Não enviar automaticamente os preços, custos ou dados operacionais internos à
GLS sem necessidade e sem confirmação do contrato. O valor a cobrar ao
destinatário não deve ser confundido com o preço interno do envio.

## Resposta e segurança da integração — por confirmar

- Identificar na resposta o identificador GLS, número de expedição, tracking,
  etiquetas e erros realmente devolvidos; guardar a associação ao envio interno.
- Confirmar se a criação e a emissão de etiquetas são uma ou duas operações.
- Confirmar como evitar duplicados em falhas de comunicação: referência única,
  pesquisa/reconciliação e eventual idempotência suportada pela GLS. Não repetir
  cegamente uma criação cujo resultado seja desconhecido.
- Validar credenciais, ambiente de testes, endpoint e serviços autorizados com a
  GLS; não guardar segredos na documentação ou no repositório.
- Confirmar campos obrigatórios, formatos, limitações, códigos de país/serviço e
  regras específicas para ilhas, alfândega e entregas internacionais.

Nenhuma chamada à GLS nem alteração de dados foi realizada neste levantamento.
