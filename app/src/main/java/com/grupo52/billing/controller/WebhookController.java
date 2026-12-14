package com.grupo52.billing.controller;

import com.grupo52.billing.gateway.mercadopago.AssinaturaWebhook;
import com.grupo52.billing.usecase.CobrancaUseCase;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

// público no gateway; vale a assinatura x-signature. Erro técnico devolve 500 e o mercado pago reenvia
@Slf4j
@RestController
@RequiredArgsConstructor
public class WebhookController {

    private static final int MAX_CORPO = 10000;

    private final AssinaturaWebhook assinatura;
    private final CobrancaUseCase useCase;
    private final ObjectMapper json;

    @PostMapping("/webhooks/mercadopago")
    public ResponseEntity<Void> receber(@RequestHeader(name = "x-signature", required = false) String xSignature,
                                        @RequestHeader(name = "x-request-id", required = false) String xRequestId,
                                        @RequestParam(name = "data.id", required = false) String dataId,
                                        @RequestParam(name = "type", required = false) String tipo,
                                        @RequestBody(required = false) String corpo) {
        JsonNode raiz = ler(corpo);
        String id = dataId != null ? dataId : texto(raiz.path("data"), "id");
        if (!assinatura.valida(xSignature, xRequestId, id)) {
            log.warn("notificação do mercado pago com assinatura inválida, request-id {}", xRequestId);
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }
        String t = tipo != null ? tipo : texto(raiz, "type");
        String guardado = corpo == null || corpo.length() <= MAX_CORPO ? corpo : corpo.substring(0, MAX_CORPO);
        useCase.notificacao(t, texto(raiz, "action"), id, xRequestId, guardado);
        return ResponseEntity.ok().build();
    }

    private JsonNode ler(String corpo) {
        try {
            return corpo == null || corpo.isBlank() ? json.createObjectNode() : json.readTree(corpo);
        } catch (RuntimeException e) {
            return json.createObjectNode();
        }
    }

    private static String texto(JsonNode n, String campo) {
        return n.hasNonNull(campo) ? n.get(campo).asString() : null;
    }
}
