package com.grupo52.billing.integracao;

import com.grupo52.billing.messaging.Limpeza;
import com.grupo52.billing.usecase.ConsultaPendentes;
import com.grupo52.billing.usecase.CobrancaUseCase;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

class ManutencaoIntegracaoTest extends IntegracaoBase {

    @Autowired
    private Limpeza limpeza;

    @Test
    void limpezaApagaSoOQueTemMaisDeSeteDias() {
        comando("CancelarOrcamento", 50, "{}");
        LocalDateTime velho = LocalDateTime.now().minusDays(8);
        jdbc.update("update outbox set enviado_em = ?", velho);
        jdbc.update("update mensagem_processada set processada_em = ?", velho);
        comando("CancelarOrcamento", 51, "{}");

        limpeza.limpar();
        limpeza.limpar();

        assertThat(outbox.count()).isEqualTo(1);
        assertThat(jdbc.queryForObject("select count(*) from mensagem_processada", Integer.class)).isEqualTo(1);
    }

    @Test
    void jobDeConsultaChamaOCasoDeUso() {
        CobrancaUseCase cobrancas = mock(CobrancaUseCase.class);
        new ConsultaPendentes(cobrancas).consultar();
        verify(cobrancas).consultarPendentes(0);
    }
}
