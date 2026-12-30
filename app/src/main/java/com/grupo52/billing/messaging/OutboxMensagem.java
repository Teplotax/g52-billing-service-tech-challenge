package com.grupo52.billing.messaging;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;
import java.util.UUID;

@Entity
@Table(name = "outbox")
@Getter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class OutboxMensagem {

    private static final int MAX_ERRO = 1000;
    private static final long MAX_ESPERA_S = 300;

    @Id
    private UUID id;

    private String destino;
    private String tipo;
    private String correlationId;
    private String sagaId;
    private String trace;
    private String corpo;
    private LocalDateTime criadoEm;
    private LocalDateTime proximaTentativa;
    private LocalDateTime enviadoEm;
    private int tentativas;
    private String ultimoErro;

    public void enviada(LocalDateTime agora) {
        enviadoEm = agora;
        ultimoErro = null;
    }

    // espera dobra a cada falha, até 5 minutos
    public void falhou(String erro, LocalDateTime agora) {
        tentativas++;
        long espera = Math.min(1L << Math.min(tentativas, 20), MAX_ESPERA_S);
        proximaTentativa = agora.plusSeconds(espera);
        ultimoErro = erro == null || erro.length() <= MAX_ERRO ? erro : erro.substring(0, MAX_ERRO);
    }
}
