package com.grupo52.billing.integracao;

import com.grupo52.billing.gateway.mercadopago.MercadoPagoException;
import com.grupo52.billing.messaging.Processadas;
import com.grupo52.billing.usecase.CobrancaUseCase;
import jakarta.mail.internet.MimeMessage;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import tools.jackson.databind.JsonNode;

import java.time.LocalDateTime;
import java.util.UUID;

import static com.github.tomakehurst.wiremock.client.WireMock.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class CobrancaIntegracaoTest extends IntegracaoBase {

    private static final long OS = 30;

    @Autowired
    private CobrancaUseCase cobrancas;

    @Autowired
    private Processadas processadas;

    @BeforeEach
    void orcamentoAprovado() throws Exception {
        gerarOrcamento(OS);
        mvc.perform(MockMvcRequestBuilders.post("/ordensDeServico/" + OS + "/aprovar")).andExpect(status().isOk());
        MP.stubFor(post("/checkout/preferences").willReturn(okJson(
                "{\"id\":\"pref-30\",\"init_point\":\"https://mp.teste/checkout?pref_id=pref-30\"}")));
        MP.stubFor(put(urlPathMatching("/checkout/preferences/.*")).willReturn(okJson("{}")));
        MP.stubFor(get(urlPathEqualTo("/v1/payments/search")).willReturn(okJson("{\"results\":[]}")));
    }

    private String criarCobranca() {
        return comando("CriarCobranca", OS, "{\"valor\":225.00,\"servicos\":[1,2]}");
    }

    private static String pagamento(String id, String status) {
        return """
                {"id":%s,"status":"%s","status_detail":"detalhe-%s","external_reference":"30",
                 "transaction_amount":225.00,"payment_method_id":"pix"}
                """.formatted(id, status, status);
    }

    private ResultActions webhook(String dataId) throws Exception {
        String requestId = UUID.randomUUID().toString();
        return mvc.perform(MockMvcRequestBuilders.post("/webhooks/mercadopago").param("data.id", dataId).param("type", "payment")
                .header("x-signature", assinatura(dataId, requestId, "1733580000"))
                .header("x-request-id", requestId)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"action\":\"payment.updated\",\"type\":\"payment\",\"data\":{\"id\":\"" + dataId + "\"}}"));
    }

    private String statusPagamento() {
        return jdbc.queryForObject("select status from pagamento where os_id = ?", String.class, OS);
    }

    @Test
    void criaCobrancaComChaveDeIdempotenciaEEnviaOLink() throws Exception {
        String id = criarCobranca();

        MP.verify(postRequestedFor(urlEqualTo("/checkout/preferences"))
                .withHeader("X-Idempotency-Key", equalTo(id))
                .withHeader("Authorization", equalTo("Bearer TEST-token"))
                .withRequestBody(matchingJsonPath("$.external_reference", equalTo("30")))
                .withRequestBody(matchingJsonPath("$.notification_url", equalTo("https://api.teste/webhooks/mercadopago")))
                .withRequestBody(matchingJsonPath("$.items[0].unit_price", equalTo("225.0"))));

        JsonNode r = resposta("CobrancaCriada");
        assertThat(r.at("/payload/link").asString()).isEqualTo("https://mp.teste/checkout?pref_id=pref-30");
        assertThat(r.get("sagaId").asString()).isEqualTo("saga-30");
        assertThat(statusPagamento()).isEqualTo("PENDENTE");
        verify(mail, times(2)).send(any(MimeMessage.class));

        // reenvio com outro messageId não cria outra preferência
        criarCobranca();
        assertThat(respostas("CobrancaCriada")).hasSize(2);
        MP.verify(1, postRequestedFor(urlEqualTo("/checkout/preferences")));

        mvc.perform(MockMvcRequestBuilders.get("/pagamentos/" + OS))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PENDENTE"))
                .andExpect(jsonPath("$.valor").value(225.0));
    }

    @Test
    void semValorUsaOTotalAprovado() {
        comando("CriarCobranca", OS, "{}");
        assertThat(resposta("CobrancaCriada").at("/payload/valor").decimalValue()).isEqualByComparingTo("225");
    }

    @Test
    void cobrancaSemOrcamentoAprovadoFalha() {
        gerarOrcamento(31);
        comando("CriarCobranca", 31, "{\"valor\":10}");
        comando("CriarCobranca", 32, "{\"valor\":10}");
        comando("CriarCobranca", OS, "{\"valor\":0}");
        assertThat(respostas("CobrancaFalhou")).hasSize(3);
        MP.verify(0, postRequestedFor(urlEqualTo("/checkout/preferences")));
    }

    @Test
    void erroTecnicoVoltaParaAFilaEDesisteNoUltimoRecebimento() {
        MP.stubFor(post("/checkout/preferences").willReturn(serverError()));
        String id = UUID.randomUUID().toString();
        String corpo = envelope(id, "CriarCobranca", OS, "{\"valor\":225.00}");

        assertThatThrownBy(() -> despachante.processar(corpo, 1)).isInstanceOf(MercadoPagoException.class);
        assertThat(processadas.jaProcessada(id)).isFalse();

        despachante.processar(corpo, 5);
        assertThat(resposta("CobrancaFalhou").at("/payload/motivo").asString()).contains("Mercado Pago");
        assertThat(jdbc.queryForObject("select count(*) from pagamento", Integer.class)).isZero();
    }

    @Test
    void recusaDoMercadoPagoFalhaNaHora() {
        MP.stubFor(post("/checkout/preferences").willReturn(badRequest().withBody("{\"message\":\"invalid\"}")));
        criarCobranca();
        assertThat(respostas("CobrancaFalhou")).hasSize(1);
    }

    @Test
    void cobrancaEncerradaNaoReabre() {
        criarCobranca();
        comando("CancelarCobranca", OS, "{\"motivo\":\"prazo\"}");
        criarCobranca();
        assertThat(resposta("CobrancaFalhou").at("/payload/motivo").asString()).contains("CANCELADO");
    }

    @Test
    void webhookAprovadoConfirmaUmaVezSo() throws Exception {
        criarCobranca();
        MP.stubFor(get("/v1/payments/555").willReturn(okJson(pagamento("555", "approved"))));

        webhook("555").andExpect(status().isOk());
        webhook("555").andExpect(status().isOk());

        assertThat(statusPagamento()).isEqualTo("APROVADO");
        JsonNode r = resposta("PagamentoConfirmado");
        assertThat(respostas("PagamentoConfirmado")).hasSize(1);
        assertThat(r.at("/payload/mpPagamentoId").asString()).isEqualTo("555");
        assertThat(r.at("/payload/metodo").asString()).isEqualTo("pix");
        assertThat(r.get("correlationId").asString()).isEqualTo("corr-30");
        assertThat(jdbc.queryForObject("select count(*) from notificacao_mercado_pago", Integer.class)).isEqualTo(2);
    }

    @Test
    void webhookSemAssinaturaValidaEhRecusado() throws Exception {
        mvc.perform(MockMvcRequestBuilders.post("/webhooks/mercadopago").param("data.id", "1").param("type", "payment"))
                .andExpect(status().isUnauthorized());
        mvc.perform(MockMvcRequestBuilders.post("/webhooks/mercadopago").param("data.id", "1")
                        .header("x-signature", assinatura("2", "r", "1")).header("x-request-id", "r"))
                .andExpect(status().isUnauthorized());
        mvc.perform(MockMvcRequestBuilders.post("/webhooks/mercadopago").header("x-signature", "lixo").content("nao é json"))
                .andExpect(status().isUnauthorized());
        assertThat(jdbc.queryForObject("select count(*) from notificacao_mercado_pago", Integer.class)).isZero();
    }

    @Test
    void webhookLeOIdDoCorpoEIgnoraOutrosTipos() throws Exception {
        String requestId = "req-1";
        mvc.perform(MockMvcRequestBuilders.post("/webhooks/mercadopago")
                        .header("x-signature", assinatura("abc", requestId, "1")).header("x-request-id", requestId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"type\":\"merchant_order\",\"data\":{\"id\":\"ABC\"}}"))
                .andExpect(status().isOk());
        MP.verify(0, getRequestedFor(urlPathMatching("/v1/payments/.*")));
    }

    @Test
    void webhookDePagamentoInexistenteOuForaDoAr() throws Exception {
        criarCobranca();
        MP.stubFor(get("/v1/payments/404").willReturn(notFound()));
        MP.stubFor(get("/v1/payments/500").willReturn(serviceUnavailable()));
        MP.stubFor(get("/v1/payments/600").willReturn(okJson("{\"id\":600,\"status\":\"approved\",\"external_reference\":\"x\"}")));
        MP.stubFor(get("/v1/payments/700").willReturn(okJson("{\"id\":700,\"status\":\"approved\",\"external_reference\":\"999\"}")));

        webhook("404").andExpect(status().isOk());
        webhook("600").andExpect(status().isOk());
        webhook("700").andExpect(status().isOk());
        // o mercado pago reenvia quando recebe erro
        webhook("500").andExpect(status().isInternalServerError());
        assertThat(statusPagamento()).isEqualTo("PENDENTE");
    }

    @Test
    void pagamentoRecusadoEDepoisCancelado() throws Exception {
        criarCobranca();
        MP.stubFor(get("/v1/payments/556").willReturn(okJson(pagamento("556", "rejected"))));
        webhook("556").andExpect(status().isOk());
        assertThat(statusPagamento()).isEqualTo("RECUSADO");
        assertThat(resposta("PagamentoRecusado").at("/payload/motivo").asString()).isEqualTo("detalhe-rejected");

        comando("CancelarCobranca", OS, "{\"motivo\":\"pagamento recusado\"}");
        assertThat(statusPagamento()).isEqualTo("CANCELADO");
        assertThat(respostas("CobrancaCancelada")).hasSize(1);
        // recusado ainda tem link valendo
        MP.verify(1, putRequestedFor(urlPathMatching("/checkout/preferences/.*")));
    }

    @Test
    void pagamentoRecusadoPodeSerTentadoDeNovo() throws Exception {
        criarCobranca();
        MP.stubFor(get("/v1/payments/556").willReturn(okJson(pagamento("556", "rejected"))));
        MP.stubFor(get("/v1/payments/557").willReturn(okJson(pagamento("557", "approved"))));
        webhook("556");
        webhook("556");
        assertThat(respostas("PagamentoRecusado")).hasSize(1);

        webhook("557").andExpect(status().isOk());
        assertThat(statusPagamento()).isEqualTo("APROVADO");
        assertThat(resposta("PagamentoConfirmado").at("/payload/mpPagamentoId").asString()).isEqualTo("557");
        MP.verify(0, postRequestedFor(urlPathMatching("/v1/payments/.*/refunds")));
    }

    @Test
    void linkVencidoEhRenovadoNoMesmoPagamento() throws Exception {
        criarCobranca();
        jdbc.update("update pagamento set status = 'RECUSADO', expira_em = ?", LocalDateTime.of(2020, 1, 1, 0, 0));
        MP.stubFor(post("/checkout/preferences").willReturn(okJson("{\"id\":\"pref-31\",\"init_point\":\"https://mp.teste/novo\"}")));

        criarCobranca();

        assertThat(respostas("CobrancaCriada")).hasSize(2);
        assertThat(resposta("CobrancaCriada").at("/payload/link").asString()).isEqualTo("https://mp.teste/novo");
        assertThat(jdbc.queryForObject("select count(*) from pagamento", Integer.class)).isEqualTo(1);
        mvc.perform(MockMvcRequestBuilders.get("/pagamentos/" + OS))
                .andExpect(jsonPath("$.status").value("PENDENTE"))
                .andExpect(jsonPath("$.link").value("https://mp.teste/novo"));
        // orçamento e os dois links
        verify(mail, times(3)).send(any(MimeMessage.class));
    }

    @Test
    void linkVencidoMasPagoConfirmaSemCobrarDeNovo() {
        criarCobranca();
        jdbc.update("update pagamento set expira_em = ?", LocalDateTime.of(2020, 1, 1, 0, 0));
        MP.stubFor(get(urlPathEqualTo("/v1/payments/search")).willReturn(okJson(
                "{\"results\":[" + pagamento("558", "approved") + "]}")));

        criarCobranca();

        assertThat(statusPagamento()).isEqualTo("APROVADO");
        assertThat(respostas("PagamentoConfirmado")).hasSize(1);
        MP.verify(1, postRequestedFor(urlEqualTo("/checkout/preferences")));
    }

    @Test
    void segundoPagamentoAprovadoEhEstornado() throws Exception {
        criarCobranca();
        MP.stubFor(get("/v1/payments/555").willReturn(okJson(pagamento("555", "approved"))));
        MP.stubFor(get("/v1/payments/559").willReturn(okJson(pagamento("559", "approved"))));
        MP.stubFor(post("/v1/payments/559/refunds").willReturn(okJson("{\"id\":9004}")));
        webhook("555");
        webhook("559").andExpect(status().isOk());
        webhook("559").andExpect(status().isOk());

        MP.verify(postRequestedFor(urlEqualTo("/v1/payments/559/refunds")).withHeader("X-Idempotency-Key", equalTo("repetido-559")));
        MP.verify(0, postRequestedFor(urlEqualTo("/v1/payments/555/refunds")));

        // a notificação do estorno do repetido não mexe no pagamento que valeu
        MP.stubFor(get("/v1/payments/559").willReturn(okJson(pagamento("559", "refunded"))));
        webhook("559");
        assertThat(statusPagamento()).isEqualTo("APROVADO");
        mvc.perform(MockMvcRequestBuilders.get("/pagamentos/" + OS))
                .andExpect(jsonPath("$.mpPagamentoId").value("555"))
                .andExpect(jsonPath("$.estornos.length()").value(1))
                .andExpect(jsonPath("$.estornos[0].valor").value(225.0));
    }

    @Test
    void consultaIgnoraPagamentoDeOutraOsComOMesmoId() {
        criarCobranca();
        String antigo = pagamento("560", "approved").replace("{\"id\"", "{\"date_created\":\"2020-01-01T10:00:00.000-04:00\",\"id\"");
        MP.stubFor(get(urlPathEqualTo("/v1/payments/search")).willReturn(okJson("{\"results\":[" + antigo + "]}")));
        cobrancas.consultarPendentes(10);
        assertThat(statusPagamento()).isEqualTo("PENDENTE");
        assertThat(respostas("PagamentoConfirmado")).isEmpty();
    }

    @Test
    void cancelarPendenteExpiraAPreferencia() {
        criarCobranca();
        comando("CancelarCobranca", OS, "{\"motivo\":\"prazo vencido\"}");
        comando("CancelarCobranca", OS, "{}");
        comando("CancelarCobranca", 990, "{}");

        MP.verify(1, putRequestedFor(urlEqualTo("/checkout/preferences/pref-30"))
                .withRequestBody(matchingJsonPath("$.expires", equalTo("true"))));
        assertThat(statusPagamento()).isEqualTo("CANCELADO");
        assertThat(respostas("CobrancaCancelada")).hasSize(3);
    }

    @Test
    void preferenciaQueNaoExpiraNaoTravaOCancelamento() {
        criarCobranca();
        MP.stubFor(put(urlPathMatching("/checkout/preferences/.*")).willReturn(notFound()));
        comando("CancelarCobranca", OS, "{}");
        assertThat(statusPagamento()).isEqualTo("CANCELADO");

        MP.stubFor(put(urlPathMatching("/checkout/preferences/.*")).willReturn(serverError()));
        jdbc.update("update pagamento set status = 'PENDENTE'");
        assertThatThrownBy(() -> comando("CancelarCobranca", OS, "{}")).isInstanceOf(MercadoPagoException.class);
    }

    @Test
    void corridaPagamentoAprovadoAntesDaNotificacaoEstornaNoCancelamento() {
        criarCobranca();
        MP.stubFor(get(urlPathEqualTo("/v1/payments/search")).willReturn(okJson(
                "{\"results\":[" + pagamento("777", "approved") + "]}")));
        MP.stubFor(post("/v1/payments/777/refunds").willReturn(okJson("{\"id\":9001,\"amount\":225.00}")));

        String id = comando("CancelarCobranca", OS, "{\"motivo\":\"equipe cancelou\"}");

        MP.verify(postRequestedFor(urlEqualTo("/v1/payments/777/refunds")).withHeader("X-Idempotency-Key", equalTo(id)));
        assertThat(statusPagamento()).isEqualTo("ESTORNADO");
        JsonNode r = resposta("PagamentoEstornado");
        assertThat(r.at("/payload/valor").decimalValue()).isEqualByComparingTo("225");
        assertThat(r.at("/payload/mpEstornoId").asString()).isEqualTo("9001");
    }

    @Test
    void estornoDePagamentoAprovadoEhIdempotente() throws Exception {
        criarCobranca();
        MP.stubFor(get("/v1/payments/555").willReturn(okJson(pagamento("555", "approved"))));
        MP.stubFor(post("/v1/payments/555/refunds").willReturn(okJson("{\"id\":9002}")));
        webhook("555");

        comando("EstornarPagamento", OS, "{\"motivo\":\"equipe cancelou depois do pagamento\"}");
        comando("EstornarPagamento", OS, "{}");
        comando("CancelarCobranca", OS, "{}");

        MP.verify(1, postRequestedFor(urlEqualTo("/v1/payments/555/refunds")));
        assertThat(respostas("PagamentoEstornado")).hasSize(3)
                .allSatisfy(r -> assertThat(r.at("/payload/valor").decimalValue()).isEqualByComparingTo("225"));
        mvc.perform(MockMvcRequestBuilders.get("/pagamentos/" + OS))
                .andExpect(jsonPath("$.status").value("ESTORNADO"))
                .andExpect(jsonPath("$.estornos[0].mpEstornoId").value("9002"));
    }

    @Test
    void estornoSemPagamentoRespondeComValorZero() {
        comando("EstornarPagamento", 991, "{}");
        criarCobranca();
        comando("EstornarPagamento", OS, "{}");
        comando("EstornarPagamento", OS, "{}");
        assertThat(respostas("PagamentoEstornado")).hasSize(3)
                .allSatisfy(r -> assertThat(r.at("/payload/valor").decimalValue()).isEqualByComparingTo("0"));
        assertThat(statusPagamento()).isEqualTo("CANCELADO");
    }

    @Test
    void erroNoEstornoVoltaParaAFila() throws Exception {
        criarCobranca();
        MP.stubFor(get("/v1/payments/555").willReturn(okJson(pagamento("555", "approved"))));
        MP.stubFor(post("/v1/payments/555/refunds").willReturn(aResponse().withStatus(429)));
        webhook("555");
        assertThatThrownBy(() -> comando("EstornarPagamento", OS, "{}"))
                .isInstanceOfSatisfying(MercadoPagoException.class, e -> assertThat(e.isTecnico()).isTrue());
        assertThat(statusPagamento()).isEqualTo("APROVADO");
    }

    @Test
    void consultaPeriodicaPegaNotificacaoPerdida() {
        criarCobranca();
        MP.stubFor(get(urlPathEqualTo("/v1/payments/search")).willReturn(okJson(
                "{\"results\":[" + pagamento("901", "rejected") + "," + pagamento("900", "approved") + "]}")));

        cobrancas.consultarPendentes(10);
        cobrancas.consultarPendentes(10);

        assertThat(statusPagamento()).isEqualTo("APROVADO");
        assertThat(respostas("PagamentoConfirmado")).hasSize(1);
    }

    @Test
    void consultaPeriodicaToleraErro() {
        criarCobranca();
        MP.stubFor(get(urlPathEqualTo("/v1/payments/search")).willReturn(serverError()));
        cobrancas.consultarPendentes(10);
        assertThat(statusPagamento()).isEqualTo("PENDENTE");
    }

    @Test
    void pagamentoAprovadoDepoisDoCancelamentoEhEstornado() throws Exception {
        criarCobranca();
        comando("CancelarCobranca", OS, "{}");
        MP.stubFor(get("/v1/payments/888").willReturn(okJson(pagamento("888", "approved"))));
        MP.stubFor(post("/v1/payments/888/refunds").willReturn(okJson("{\"id\":9003,\"amount\":225.00}")));

        webhook("888").andExpect(status().isOk());

        MP.verify(postRequestedFor(urlEqualTo("/v1/payments/888/refunds")).withHeader("X-Idempotency-Key", equalTo("tardio-888")));
        assertThat(statusPagamento()).isEqualTo("ESTORNADO");
        assertThat(respostas("PagamentoConfirmado")).isEmpty();
    }

    @Test
    void devolvidoNoMercadoPagoMarcaEstornado() throws Exception {
        criarCobranca();
        MP.stubFor(get("/v1/payments/555").willReturn(okJson(pagamento("555", "approved"))));
        webhook("555");
        MP.stubFor(get("/v1/payments/555").willReturn(okJson(pagamento("555", "refunded"))));
        webhook("555");
        assertThat(statusPagamento()).isEqualTo("ESTORNADO");
    }

    @Test
    void pagamentoInexistenteDa404() throws Exception {
        mvc.perform(MockMvcRequestBuilders.get("/pagamentos/999")).andExpect(status().isNotFound());
    }
}
