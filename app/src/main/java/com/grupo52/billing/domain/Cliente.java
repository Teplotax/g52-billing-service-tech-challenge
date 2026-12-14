package com.grupo52.billing.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;

// cópia do cadastro do OS Service, chega no GerarOrcamento
@Embeddable
public record Cliente(
        @Column(name = "cliente_nome") String nome,
        @Column(name = "cliente_email") String email,
        @Column(name = "cliente_documento") String documento) {
}
