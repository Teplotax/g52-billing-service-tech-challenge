package com.grupo52.billing.gateway;

import com.grupo52.billing.gateway.mercadopago.MercadoPagoClient;
import com.grupo52.billing.gateway.mercadopago.MercadoPagoException;
import com.grupo52.billing.gateway.mercadopago.PagamentoMp;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MercadoPagoClientTest {

    @Test
    void semConexaoEhErroTecnico() {
        MercadoPagoClient mp = new MercadoPagoClient("http://localhost:1", "x");
        assertThatThrownBy(() -> mp.consultarPagamento("1"))
                .isInstanceOfSatisfying(MercadoPagoException.class, e -> assertThat(e.isTecnico()).isTrue());
    }

    @Test
    void statusDoPagamento() {
        assertThat(new PagamentoMp("1", "approved", null, 1L, BigDecimal.ONE, "pix", null).aprovado()).isTrue();
        assertThat(new PagamentoMp("1", "cancelled", null, 1L, null, null, null).recusado()).isTrue();
        assertThat(new PagamentoMp("1", "charged_back", null, 1L, null, null, null).devolvido()).isTrue();
        PagamentoMp pendente = new PagamentoMp("1", "in_process", null, 1L, null, null, null);
        assertThat(pendente.aprovado() || pendente.recusado() || pendente.devolvido()).isFalse();
    }
}
