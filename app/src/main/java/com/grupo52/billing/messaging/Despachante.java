package com.grupo52.billing.messaging;

import com.grupo52.billing.dto.evento.GerarOrcamento;
import com.grupo52.billing.usecase.CobrancaUseCase;
import com.grupo52.billing.usecase.NotaFiscalUseCase;
import com.grupo52.billing.usecase.OrcamentoUseCase;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.MDC;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;

// lê o envelope e chama o passo certo; exceção faz a mensagem voltar para a fila
@Slf4j
@Component
@RequiredArgsConstructor
public class Despachante {

    private final OrcamentoUseCase orcamentos;
    private final CobrancaUseCase cobrancas;
    private final NotaFiscalUseCase notas;
    private final ObjectMapper json;

    public void processar(String corpo, int tentativa) {
        JsonNode raiz = json.readTree(corpo);
        Comando c = new Comando(texto(raiz, "messageId"), texto(raiz, "type"), texto(raiz, "sagaId"),
                raiz.hasNonNull("osId") ? raiz.get("osId").asLong() : null, texto(raiz, "correlationId"), raiz.get("payload"));
        if (c.messageId() == null || c.type() == null || c.osId() == null) {
            log.error("mensagem sem messageId, type ou osId descartada: {}", corpo);
            return;
        }
        if (c.correlationId() != null) MDC.put("correlationId", c.correlationId());
        try {
            switch (c.type()) {
                case "GerarOrcamento" -> orcamentos.gerar(c, json.treeToValue(c.payload(), GerarOrcamento.class));
                case "CancelarOrcamento" -> orcamentos.cancelar(c, c.texto("motivo"));
                case "CriarCobranca" -> cobrancas.criar(c, decimal(c.payload(), "valor"), tentativa);
                case "CancelarCobranca" -> cobrancas.cancelar(c, c.texto("motivo"));
                case "EstornarPagamento" -> cobrancas.estornar(c, c.texto("motivo"));
                case "EmitirNotaFiscal" -> notas.emitir(c);
                default -> log.warn("comando desconhecido {} descartado", c.type());
            }
        } finally {
            MDC.remove("correlationId");
        }
    }

    private static BigDecimal decimal(JsonNode payload, String campo) {
        return payload != null && payload.hasNonNull(campo) ? payload.get(campo).decimalValue() : null;
    }

    private static String texto(JsonNode raiz, String campo) {
        return raiz.hasNonNull(campo) ? raiz.get(campo).asString() : null;
    }
}
