package com.grupo52.billing.messaging;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import software.amazon.awssdk.services.sqs.SqsClient;
import software.amazon.awssdk.services.sqs.model.GetQueueUrlResponse;
import software.amazon.awssdk.services.sqs.model.SendMessageRequest;
import software.amazon.awssdk.services.sqs.model.SendMessageResponse;
import software.amazon.awssdk.services.sqs.model.SqsException;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class OutboxPublisherTest {

    private static final Instant AGORA = Instant.parse("2026-12-07T10:00:00Z");
    private static final LocalDateTime AGORA_LOCAL = LocalDateTime.ofInstant(AGORA, ZoneOffset.UTC);

    private final OutboxRepository repository = mock(OutboxRepository.class);
    private final SqsClient sqs = mock(SqsClient.class);
    private OutboxPublisher publisher;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        publisher = new OutboxPublisher(repository, sqs, new Filas("g52-billing-commands-dev", "g52-os-saga-replies-dev"),
                Clock.fixed(AGORA, ZoneOffset.UTC));
        ReflectionTestUtils.setField(publisher, "lote", 10);
        when(sqs.getQueueUrl(any(Consumer.class)))
                .thenReturn(GetQueueUrlResponse.builder().queueUrl("https://sqs/os").build());
    }

    private static OutboxMensagem msg(String destino, String correlationId) {
        return OutboxMensagem.builder().id(UUID.randomUUID()).destino(destino).tipo("OrcamentoGerado")
                .correlationId(correlationId).corpo("{}").criadoEm(AGORA_LOCAL).proximaTentativa(AGORA_LOCAL).build();
    }

    @Test
    @SuppressWarnings("unchecked")
    void enviaEMarcaComoEnviadaGuardandoAUrl() {
        OutboxMensagem a = msg("os", "c-1");
        OutboxMensagem b = msg("os", null);
        when(repository.pendentes(any(), any())).thenReturn(List.of(a, b));
        when(sqs.sendMessage(any(Consumer.class))).thenAnswer(inv -> {
            SendMessageRequest.Builder req = SendMessageRequest.builder();
            ((Consumer<SendMessageRequest.Builder>) inv.getArgument(0)).accept(req);
            SendMessageRequest r = req.build();
            assertThat(r.queueUrl()).isEqualTo("https://sqs/os");
            assertThat(r.messageAttributes()).containsKey("type");
            return SendMessageResponse.builder().build();
        });

        publisher.publicar();

        assertThat(a.getEnviadoEm()).isEqualTo(AGORA_LOCAL);
        assertThat(b.getEnviadoEm()).isEqualTo(AGORA_LOCAL);
        verify(sqs, times(1)).getQueueUrl(any(Consumer.class));
        verify(sqs, times(2)).sendMessage(any(Consumer.class));
    }

    @Test
    void filaNaoConfiguradaContaComoFalha() {
        OutboxMensagem outro = msg("xpto", null);
        when(repository.pendentes(any(), any())).thenReturn(List.of(outro));

        publisher.publicar();

        assertThat(outro.getEnviadoEm()).isNull();
        assertThat(outro.getTentativas()).isEqualTo(1);
        assertThat(outro.getProximaTentativa()).isEqualTo(AGORA_LOCAL.plusSeconds(2));
        assertThat(outro.getUltimoErro()).contains("fila não configurada");
    }

    @Test
    void filaEmBrancoContaComoFalha() {
        publisher = new OutboxPublisher(repository, sqs, new Filas("e", " "), Clock.fixed(AGORA, ZoneOffset.UTC));
        OutboxMensagem m = msg("os", null);
        when(repository.pendentes(any(), any())).thenReturn(List.of(m));
        publisher.publicar();
        assertThat(m.getUltimoErro()).contains("fila não configurada");
    }

    @Test
    @SuppressWarnings("unchecked")
    void erroDoSqsReagenda() {
        OutboxMensagem m = msg("os", null);
        when(repository.pendentes(any(), any())).thenReturn(List.of(m));
        when(sqs.sendMessage(any(Consumer.class))).thenThrow(SqsException.builder().message("fora").build());

        publisher.publicar();

        assertThat(m.getTentativas()).isEqualTo(1);
        assertThat(m.getUltimoErro()).startsWith("SqsException");
    }

    @Test
    void esperaDobraAteCincoMinutosETruncaOErro() {
        OutboxMensagem m = msg("os", null);
        for (int i = 0; i < 30; i++) m.falhou("x".repeat(2000), AGORA_LOCAL);
        assertThat(m.getProximaTentativa()).isEqualTo(AGORA_LOCAL.plusSeconds(300));
        assertThat(m.getUltimoErro()).hasSize(1000);

        m.falhou(null, AGORA_LOCAL);
        assertThat(m.getUltimoErro()).isNull();
        m.enviada(AGORA_LOCAL);
        assertThat(m.getEnviadoEm()).isEqualTo(AGORA_LOCAL);
    }
}
