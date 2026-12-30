package com.grupo52.billing.messaging;

import com.grupo52.billing.observability.Rastreio;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.domain.Limit;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import software.amazon.awssdk.services.sqs.SqsClient;
import software.amazon.awssdk.services.sqs.model.MessageAttributeValue;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "app.outbox.publicar", havingValue = "true")
public class OutboxPublisher {

    private final OutboxRepository repository;
    private final SqsClient sqs;
    private final Filas filas;
    private final Clock clock;
    private final Map<String, String> urls = new ConcurrentHashMap<>();

    @Value("${app.outbox.lote:10}")
    private int lote;

    @Scheduled(fixedDelayString = "${app.outbox.intervalo-ms:1000}")
    @Transactional
    public void publicar() {
        List<OutboxMensagem> pendentes = repository.pendentes(LocalDateTime.now(clock), Limit.of(lote));
        for (OutboxMensagem msg : pendentes) {
            try {
                enviar(msg);
                msg.enviada(LocalDateTime.now(clock));
            } catch (Exception e) {
                log.warn("falha ao publicar {} {} para {}: {}", msg.getTipo(), msg.getId(), msg.getDestino(), e.getMessage());
                msg.falhou(e.getClass().getSimpleName() + ": " + e.getMessage(), LocalDateTime.now(clock));
            }
        }
    }

    private void enviar(OutboxMensagem msg) {
        String fila = filas.destino(msg.getDestino());
        if (fila == null || fila.isBlank()) {
            throw new IllegalStateException("fila não configurada para o destino " + msg.getDestino());
        }
        String url = urls.computeIfAbsent(fila, f -> sqs.getQueueUrl(r -> r.queueName(f)).queueUrl());

        Map<String, MessageAttributeValue> atributos = new HashMap<>();
        atributos.put("type", texto(msg.getTipo()));
        if (msg.getCorrelationId() != null) atributos.put("correlationId", texto(msg.getCorrelationId()));
        if (msg.getSagaId() != null) atributos.put("sagaId", texto(msg.getSagaId()));
        if (msg.getTrace() != null) atributos.put(Rastreio.TRACE, texto(msg.getTrace()));

        sqs.sendMessage(r -> r.queueUrl(url).messageBody(msg.getCorpo()).messageAttributes(atributos));
    }

    private static MessageAttributeValue texto(String valor) {
        return MessageAttributeValue.builder().dataType("String").stringValue(valor).build();
    }
}
