package com.grupo52.billing.usecase;

import com.grupo52.billing.domain.*;
import com.grupo52.billing.domain.enums.StatusOrcamento;
import com.grupo52.billing.domain.enums.StatusPagamento;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DocumentosTest {

    private final Documentos documentos = new Documentos();

    static Orcamento orcamento(Veiculo veiculo) {
        OrcamentoServico s = OrcamentoServico.builder().servicoId(1L).nome("Freio <dianteiro> & disco")
                .horasTecnicas(new BigDecimal("1.5")).precoHoras(new BigDecimal("105.00")).total(new BigDecimal("1305.00")).build();
        s.getItens().add(OrcamentoItem.builder().sku("PAST-1").nome("Pastilha").tipo("PECA").quantidade(2)
                .precoUnitario(new BigDecimal("600.00")).build());
        s.getItens().add(OrcamentoItem.builder().sku("FLU-1").tipo("INSUMO").quantidade(1).precoUnitario(BigDecimal.ZERO).build());
        Orcamento o = Orcamento.builder().osId(5L).status(StatusOrcamento.AGUARDANDO_APROVACAO)
                .cliente(new Cliente("João & Filhos", "j@x.com", "123")).veiculo(veiculo)
                .total(new BigDecimal("1305.00")).build();
        o.getServicos().add(s);
        return o;
    }

    @Test
    void orcamentoEscapaTextoETemLinkSoNoEmail() {
        String html = documentos.orcamento(orcamento(new Veiculo("ABC1D23", "Onix", 2020)), "https://x/aprovacao/5?token=a&b");
        assertThat(html).contains("Freio &lt;dianteiro&gt; &amp; disco", "João &amp; Filhos", "R$ 1.305,00",
                "Onix (2020)", "token=a&amp;b", "FLU-1");
        assertThat(documentos.orcamento(orcamento(null), null)).doesNotContain("aprovar serviços");
    }

    @Test
    void pdfsSaemValidos() {
        Orcamento o = orcamento(new Veiculo("ABC1D23", null, null));
        o.aprovar(List.of(), LocalDateTime.now());
        NotaFiscal nf = NotaFiscal.builder().osId(5L).numero("NF-2026-000005").valor(new BigDecimal("1305.00"))
                .emitidaEm(LocalDateTime.of(2026, 12, 7, 10, 0)).build();

        for (String html : List.of(documentos.orcamento(o, null), documentos.notaFiscal(o, nf))) {
            byte[] pdf = documentos.pdf(html);
            assertThat(new String(pdf, 0, 5, StandardCharsets.US_ASCII)).isEqualTo("%PDF-");
        }
        assertThat(documentos.notaFiscal(o, nf)).contains("NF-2026-000005", "07/12/2026 10:00");
    }

    @Test
    void emailDaCobranca() {
        Pagamento p = Pagamento.builder().status(StatusPagamento.PENDENTE).valor(new BigDecimal("10")).link("https://mp/x")
                .expiraEm(LocalDateTime.of(2026, 12, 8, 10, 0)).build();
        assertThat(documentos.cobranca(orcamento(null), p)).contains("R$ 10,00", "08/12/2026 10:00", "https://mp/x");
        Pagamento semPrazo = Pagamento.builder().valor(BigDecimal.ONE).link("https://mp/y").build();
        assertThat(documentos.cobranca(orcamento(null), semPrazo)).doesNotContain("vale até");
    }

    @Test
    void htmlQuebradoNaoViraPdf() {
        assertThatThrownBy(() -> documentos.pdf("<html><body><p>sem fechar")).isInstanceOf(RuntimeException.class);
        assertThat(Documentos.dinheiro(null)).isEqualTo("R$ 0,00");
        assertThat(Documentos.esc(null)).isEmpty();
    }
}
