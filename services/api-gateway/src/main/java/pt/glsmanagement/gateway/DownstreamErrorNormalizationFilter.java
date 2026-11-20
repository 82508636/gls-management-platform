package pt.glsmanagement.gateway;

import org.reactivestreams.Publisher;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.core.Ordered;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.core.io.buffer.DataBufferUtils;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.server.reactive.ServerHttpResponse;
import org.springframework.http.server.reactive.ServerHttpResponseDecorator;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/** Replaces heterogeneous downstream error bodies with the platform error contract. */
@Component
final class DownstreamErrorNormalizationFilter implements GlobalFilter, Ordered {
    private final GatewayErrorResponseWriter responseWriter;

    DownstreamErrorNormalizationFilter(GatewayErrorResponseWriter responseWriter) {
        this.responseWriter = responseWriter;
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        var decorated = new ServerHttpResponseDecorator(exchange.getResponse()) {
            @Override
            public Mono<Void> writeWith(Publisher<? extends DataBuffer> body) {
                HttpStatusCode status = getStatusCode();
                if (status == null || status.value() < 400) return super.writeWith(body);
                String path=exchange.getRequest().getPath().value();
                if((status.value()==400 || status.value()==409) && (path.startsWith("/api/pricing/")||path.equals("/api/shipments")||path.startsWith("/api/shipments/"))) {
                    return DataBufferUtils.join(body,16384).map(buffer->{
                        try { byte[] bytes=new byte[buffer.readableByteCount()];buffer.read(bytes);return safeMessage(bytes); }
                        finally { DataBufferUtils.release(buffer); }
                    }).defaultIfEmpty(GatewayErrorResponseWriter.messageFor(status))
                    .onErrorReturn(GatewayErrorResponseWriter.messageFor(status)).flatMap(message->{
                        getDelegate().getHeaders().remove("Content-Length");restoreCorrelation(exchange,getDelegate());
                        return responseWriter.write(getDelegate(),status,message);
                    });
                }
                return Flux.from(body)
                        .doOnNext(DataBufferUtils::release)
                        .then(Mono.defer(() -> {
                            getDelegate().getHeaders().remove("Content-Length");
                            restoreCorrelation(exchange, getDelegate());
                            return responseWriter.write(getDelegate(), status,
                                    GatewayErrorResponseWriter.messageFor(status));
                        }));
            }

            @Override
            public Mono<Void> writeAndFlushWith(Publisher<? extends Publisher<? extends DataBuffer>> body) {
                return writeWith(Flux.from(body).flatMapSequential(value -> value));
            }

            @Override
            public Mono<Void> setComplete() {
                HttpStatusCode status = getStatusCode();
                if (status == null || status.value() < 400) return super.setComplete();
                getDelegate().getHeaders().remove("Content-Length");
                restoreCorrelation(exchange, getDelegate());
                return responseWriter.write(getDelegate(), status,
                        GatewayErrorResponseWriter.messageFor(status));
            }
        };
        return chain.filter(exchange.mutate().response(decorated).build());
    }

    @Override
    public int getOrder() {
        return -1;
    }

    private static void restoreCorrelation(ServerWebExchange exchange, ServerHttpResponse response) {
        String id = exchange.getAttribute(pt.glsmanagement.observability.CorrelationId.ATTRIBUTE);
        if (id != null) response.getHeaders().set(CorrelationIdFilter.HEADER, id);
    }
    // Exact public business messages only. Never expose arbitrary downstream text, SQL, stack traces or input.
    private static final java.util.Set<String> PUBLIC_MESSAGES=java.util.Set.of(
        "O envio foi alterado por outro utilizador. Volte a abrir o envio antes de editar.",
        "Só pode editar envios criados e ainda por pagar.",
        "O preço foi alterado. Reveja o cálculo atualizado antes de gravar novamente.",
        "Indique a quantidade para a taxa adicional.",
        "A taxa adicional exige as dimensões de todos os volumes.",
        "A taxa associada não tem preço configurado.",
        "Selecione o fornecedor transportador para calcular a taxa.",
        "A taxa tem regras por fornecedor. Configure o transportador do serviço antes de calcular.",
        "A taxa em vigor não tem preço para este serviço/destino/fornecedor.",
        "Existem regras de taxa igualmente específicas. Corrija a configuração antes de calcular.",
        "Preço ou unidade da taxa não configurados.",
        "A quantidade da taxa não pode ser negativa.",
        "Indique um período de vigência válido para a taxa.",
        "A associação da taxa foi alterada. Reabra a tabela antes de guardar.",
        "O fornecedor selecionado não é um transportador ativo.",
        "O escalão aplicável não tem preço configurado para este serviço.",
        "O peso excede os escalões e não existe preço adicional configurado."
    );
    private static String safeMessage(byte[] bytes){
        try { var message=new com.fasterxml.jackson.databind.ObjectMapper().readTree(bytes).path("message").asText();
            if(PUBLIC_MESSAGES.contains(message))return message;
        } catch(Exception ignored) { }
        return "O pedido é inválido.";
    }
}
