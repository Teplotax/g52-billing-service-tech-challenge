package com.grupo52.billing.messaging;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;

// enviadas e processadas há mais de 7 dias saem das tabelas (ADR-010)
@Slf4j
@Component
@RequiredArgsConstructor
public class Limpeza {

    static final int DIAS = 7;

    private final OutboxRepository outbox;
    private final Processadas processadas;
    private final Clock clock;

    @Scheduled(cron = "${app.limpeza.cron:0 30 3 * * *}")
    @Transactional
    public void limpar() {
        LocalDateTime limite = LocalDateTime.now(clock).minusDays(DIAS);
        int enviadas = outbox.apagarEnviadasAntesDe(limite);
        int vistas = processadas.apagarAntesDe(limite);
        if (enviadas + vistas > 0) log.info("limpeza: {} da outbox e {} processadas", enviadas, vistas);
    }
}
