package com.grupo52.billing.integracao;

import jakarta.mail.internet.MimeMessage;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

import java.time.Year;

import com.github.tomakehurst.wiremock.client.WireMock;

import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class NotaFiscalIntegracaoTest extends IntegracaoBase {

    @Test
    void emiteUmaVezComOValorPago() throws Exception {
        gerarOrcamento(40);
        mvc.perform(post("/ordensDeServico/40/aprovar")).andExpect(status().isOk());
        MP.stubFor(WireMock.post("/checkout/preferences")
                .willReturn(okJson("{\"id\":\"p\",\"init_point\":\"https://mp/x\"}")));
        comando("CriarCobranca", 40, "{\"valor\":200.00}");
        jdbc.update("update pagamento set status = 'APROVADO' where os_id = 40");

        comando("EmitirNotaFiscal", 40, "{}");
        comando("EmitirNotaFiscal", 40, "{}");

        JsonNode r = resposta("NotaFiscalEmitida");
        assertThat(respostas("NotaFiscalEmitida")).hasSize(2);
        assertThat(r.at("/payload/numero").asString()).isEqualTo("NF-" + Year.now().getValue() + "-000040");
        assertThat(r.at("/payload/valor").decimalValue()).isEqualByComparingTo("200");
        // orçamento, cobrança e nota
        verify(mail, times(3)).send(any(MimeMessage.class));
    }

    @Test
    void semPagamentoUsaOTotalAprovadoESemOrcamentoDescarta() throws Exception {
        gerarOrcamento(41);
        comando("EmitirNotaFiscal", 41, "{}");
        comando("EmitirNotaFiscal", 42, "{}");
        assertThat(respostas("NotaFiscalEmitida")).hasSize(1);
        assertThat(resposta("NotaFiscalEmitida").at("/payload/valor").decimalValue()).isEqualByComparingTo("0");
    }
}
