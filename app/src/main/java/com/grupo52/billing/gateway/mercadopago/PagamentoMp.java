package com.grupo52.billing.gateway.mercadopago;

import java.math.BigDecimal;
import java.time.Instant;

// só o que o billing usa de /v1/payments; osId vem do external_reference
public record PagamentoMp(String id, String status, String detalhe, Long osId, BigDecimal valor, String metodo,
                          Instant criadoEm) {

    public boolean aprovado() {
        return "approved".equals(status);
    }

    public boolean recusado() {
        return "rejected".equals(status) || "cancelled".equals(status);
    }

    public boolean devolvido() {
        return "refunded".equals(status) || "charged_back".equals(status);
    }
}
