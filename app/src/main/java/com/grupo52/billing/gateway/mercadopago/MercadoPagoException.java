package com.grupo52.billing.gateway.mercadopago;

import lombok.Getter;

// técnico (5xx, 429, rede) vale tentar de novo; de negócio (4xx) não adianta
@Getter
public class MercadoPagoException extends RuntimeException {

    private final boolean tecnico;

    public MercadoPagoException(String message, boolean tecnico, Throwable cause) {
        super(message, cause);
        this.tecnico = tecnico;
    }
}
