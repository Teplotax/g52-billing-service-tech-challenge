package com.grupo52.billing.messaging;

import com.grupo52.billing.domain.Orcamento;
import com.grupo52.billing.observability.Rastreio;
import lombok.RequiredArgsConstructor;
import org.slf4j.MDC;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.Map;
import java.util.UUID;

// respostas para o orquestrador, gravadas na outbox dentro da transação de quem chamou
@Component
@RequiredArgsConstructor
public class Respostas {

    public static final String DESTINO = "os";

    private final OutboxRepository repository;
    private final ObjectMapper mapper;
    private final Clock clock;

    // sagaId e correlationId do GerarOrcamento, mesmo quando a resposta sai do cliente ou do mercado pago
    @Transactional(propagation = Propagation.MANDATORY)
    public void enviar(Orcamento o, String tipo, Object payload) {
        String correlationId = o.getCorrelationId() != null ? o.getCorrelationId() : MDC.get("correlationId");
        registrar(tipo, o.getSagaId(), o.getOsId(), correlationId, payload);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void enviar(Comando c, String tipo, Object payload) {
        registrar(tipo, c.sagaId(), c.osId(), c.correlationId(), payload == null ? Map.of() : payload);
    }

    private void registrar(String tipo, String sagaId, Long osId, String correlationId, Object payload) {
        Rastreio.marcar(null, sagaId, osId);
        UUID id = UUID.randomUUID();
        Envelope<Object> envelope = new Envelope<>(id, tipo, sagaId, osId, correlationId, clock.instant(), Envelope.PRODUCER, payload);
        LocalDateTime agora = LocalDateTime.now(clock);
        repository.save(OutboxMensagem.builder()
                .id(id)
                .destino(DESTINO)
                .tipo(tipo)
                .correlationId(correlationId)
                .sagaId(sagaId)
                .trace(Rastreio.trace())
                .corpo(mapper.writeValueAsString(envelope))
                .criadoEm(agora)
                .proximaTentativa(agora)
                .build());
    }
}
