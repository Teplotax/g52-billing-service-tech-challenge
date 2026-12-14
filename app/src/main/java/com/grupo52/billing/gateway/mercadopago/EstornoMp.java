package com.grupo52.billing.gateway.mercadopago;

import java.math.BigDecimal;

public record EstornoMp(String id, BigDecimal valor) {
}
