package com.grupo52.billing.observability;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

class EventosNegocioTest {

    @Test
    void pagamento() {
        assertThat(EventosNegocio.pagamento(1L, "APROVADO", new BigDecimal("310.00"), "pix"))
                .containsEntry("situacao", "APROVADO").containsEntry("valor", 310.0).containsEntry("detalhe", "pix");
        assertThat(EventosNegocio.pagamento(1L, "COBRADO", null, null)).containsOnlyKeys("osId", "situacao");
    }

    @Test
    void falhaDeIntegracaoNaoLevaAMensagemDoErro() {
        assertThat(EventosNegocio.integracaoFalha("EMAIL", "Teste", new IllegalStateException("cliente@email.com")))
                .containsOnlyKeys("integracao", "operacao", "erro");
        Rastreio.marcar(null, null, 9L);
        assertThat(EventosNegocio.integracaoFalha("EMAIL", "Teste", new IllegalStateException())).containsEntry("osId", 9L);
        Rastreio.limpar();
    }

    @Test
    void mensagemQueFalhou() {
        assertThat(EventosNegocio.mensagemFalhou("CriarCobranca", "s-1", 5, new IllegalStateException("x")))
                .containsEntry("tipo", "CriarCobranca").containsEntry("sagaId", "s-1")
                .containsEntry("tentativa", 5).containsEntry("erro", "IllegalStateException");
        assertThat(EventosNegocio.mensagemFalhou("X", null, 1, new RuntimeException())).doesNotContainKey("sagaId");
    }
}
