package com.grupo52.billing.usecase;

import com.grupo52.billing.observability.Rastreio;
import com.newrelic.api.agent.Trace;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

// rede de segurança para notificação perdida; a transição tem lock otimista, então réplicas em paralelo não duplicam
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "app.mercadopago.consultar-pendentes", havingValue = "true")
public class ConsultaPendentes {

    private final CobrancaUseCase cobrancas;

    @Value("${app.mercadopago.consulta-lote:50}")
    private int lote;

    @Scheduled(fixedDelayString = "${app.mercadopago.consulta-intervalo-ms:300000}", initialDelayString = "60000")
    @Trace(dispatcher = true)
    public void consultar() {
        try {
            cobrancas.consultarPendentes(lote);
        } finally {
            Rastreio.limpar();
        }
    }
}
