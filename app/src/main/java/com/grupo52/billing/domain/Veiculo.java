package com.grupo52.billing.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;

@Embeddable
public record Veiculo(
        @Column(name = "veiculo_placa") String placa,
        @Column(name = "veiculo_modelo") String modelo,
        @Column(name = "veiculo_ano") Integer ano) {
}
