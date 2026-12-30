package com.grupo52.billing.domain;

import com.grupo52.billing.domain.enums.StatusOrcamento;
import com.grupo52.billing.domain.enums.StatusPagamento;
import com.grupo52.billing.exception.ConflitoException;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DominioTest {

    private static final LocalDateTime AGORA = LocalDateTime.of(2026, 12, 7, 10, 0);

    private static Pagamento pagamento(StatusPagamento status) {
        return Pagamento.builder().osId(1L).status(status).valor(BigDecimal.TEN).build();
    }

    @Test
    void cancelarOrcamentoEhIdempotenteEGuardaAPrimeiraDecisao() {
        Orcamento o = Orcamento.builder().osId(1L).status(StatusOrcamento.AGUARDANDO_APROVACAO).build();
        o.recusar("caro", AGORA);
        assertThat(o.cancelar("saga", AGORA.plusHours(1))).isTrue();
        assertThat(o.cancelar("de novo", AGORA.plusHours(2))).isFalse();
        assertThat(o.getDecididoEm()).isEqualTo(AGORA);
        assertThat(o.getMotivo()).isEqualTo("saga");
        assertThatThrownBy(() -> o.recusar("x", AGORA)).isInstanceOf(ConflitoException.class);
    }

    @Test
    void transicoesDoPagamento() {
        Pagamento p = pagamento(StatusPagamento.PENDENTE);
        assertThat(p.recusar("1", "x".repeat(300), AGORA)).isTrue();
        assertThat(p.getDetalhe()).hasSize(200);
        assertThat(p.recusar("1", "y", AGORA)).isFalse();
        assertThat(p.recusar("2", "z", AGORA)).isTrue();
        assertThat(p.cancelar("saga", AGORA)).isTrue();
        assertThat(p.cancelar("saga", AGORA)).isFalse();
        assertThat(p.estornar("tardio", AGORA)).isTrue();
        assertThat(p.estornar("tardio", AGORA)).isFalse();

        Pagamento aprovado = pagamento(StatusPagamento.APROVADO);
        assertThat(aprovado.cancelar("x", AGORA)).isFalse();
        assertThat(aprovado.emAberto()).isFalse();
        assertThat(aprovado.confirmar("1", "pix", AGORA)).isFalse();
    }

    @Test
    void recusadoAindaPodeSerPagoERenovado() {
        Pagamento p = pagamento(StatusPagamento.PENDENTE);
        assertThat(p.vencido(AGORA)).isFalse();
        p.recusar("1", "cc_rejected", AGORA);
        p.renovar("pref-2", "https://mp/2", AGORA.plusHours(24), AGORA);
        assertThat(p.getStatus()).isEqualTo(StatusPagamento.PENDENTE);
        assertThat(p.getLink()).isEqualTo("https://mp/2");
        assertThat(p.vencido(AGORA)).isFalse();
        assertThat(p.vencido(AGORA.plusHours(24))).isTrue();

        p.recusar("2", "cc_rejected", AGORA);
        assertThat(p.confirmar("3", "pix", AGORA)).isTrue();
        assertThat(p.getStatus()).isEqualTo(StatusPagamento.APROVADO);
        assertThat(p.getDetalhe()).isNull();
    }
}
