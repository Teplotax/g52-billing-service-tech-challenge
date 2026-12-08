package com.grupo52.billing.integracao;

import com.grupo52.billing.messaging.MensagemDuplicada;
import com.grupo52.billing.messaging.Processadas;
import com.grupo52.billing.usecase.TokenAprovacao;
import jakarta.mail.internet.MimeMessage;
import jakarta.mail.internet.MimeMultipart;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import tools.jackson.databind.JsonNode;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.containsString;
import static org.mockito.Mockito.verify;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class OrcamentoIntegracaoTest extends IntegracaoBase {

    @Autowired
    private TokenAprovacao token;

    @Autowired
    private Processadas processadas;

    @Test
    void geraOrcamentoRespondeEEnviaEmailComPdf() throws Exception {
        gerarOrcamento(10);

        mvc.perform(get("/orcamentos/10"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("AGUARDANDO_APROVACAO"))
                .andExpect(jsonPath("$.total").value(225.0))
                .andExpect(jsonPath("$.servicos[1].total").value(35.0))
                .andExpect(jsonPath("$.servicos[0].itens[0].sku").value("OLEO-5W30"))
                .andExpect(jsonPath("$.veiculo.modelo").value("Onix"));

        JsonNode r = resposta("OrcamentoGerado");
        assertThat(r.get("sagaId").asString()).isEqualTo("saga-10");
        assertThat(r.get("correlationId").asString()).isEqualTo("corr-10");
        assertThat(r.get("producer").asString()).isEqualTo("billing-service");
        assertThat(r.at("/payload/total").decimalValue()).isEqualByComparingTo("225");
        assertThat(r.at("/payload/servicos").size()).isEqualTo(2);

        ArgumentCaptor<MimeMessage> email = ArgumentCaptor.forClass(MimeMessage.class);
        verify(mail).send(email.capture());
        assertThat(email.getValue().getSubject()).contains("#10");
        assertThat(email.getValue().getAllRecipients()[0].toString()).isEqualTo("ana@email.com");
        assertThat(((MimeMultipart) email.getValue().getContent()).getCount()).isEqualTo(2);
    }

    @Test
    void mensagemRepetidaNaoProcessaDeNovo() {
        String id = UUID.randomUUID().toString();
        String corpo = envelope(id, "CancelarOrcamento", 11, "{\"motivo\":\"x\"}");
        despachante.processar(corpo, 1);
        assertThatThrownBy(() -> despachante.processar(corpo, 1)).isInstanceOf(MensagemDuplicada.class);
        assertThat(respostas("OrcamentoCancelado")).hasSize(1);
    }

    @Test
    void outroGerarDaMesmaOsSoRepeteAResposta() {
        gerarOrcamento(12);
        gerarOrcamento(12);
        assertThat(respostas("OrcamentoGerado")).hasSize(2);
        assertThat(jdbc.queryForObject("select count(*) from orcamento", Integer.class)).isEqualTo(1);
    }

    @Test
    void gerarSemServicosVoltaParaAFila() {
        String id = UUID.randomUUID().toString();
        String corpo = envelope(id, "GerarOrcamento", 13, "{\"cliente\":{\"nome\":\"A\",\"documento\":\"1\"},\"servicos\":[]}");
        assertThatThrownBy(() -> despachante.processar(corpo, 1)).isInstanceOf(IllegalArgumentException.class);
        assertThat(processadas.jaProcessada(id)).isFalse();
    }

    @Test
    void mensagemSemCamposOuDesconhecidaEDescartada() {
        despachante.processar("{\"type\":\"GerarOrcamento\"}", 1);
        comando("Desconhecido", 14, "{}");
        assertThat(outbox.count()).isZero();
    }

    @Test
    void aprovacaoParcialPelaApi() throws Exception {
        gerarOrcamento(15);

        postJson("/ordensDeServico/15/aprovar", "{\"servicosAprovados\":[2]}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("APROVADO"))
                .andExpect(jsonPath("$.totalAprovado").value(35.0))
                .andExpect(jsonPath("$.servicos[0].aprovado").value(false))
                .andExpect(jsonPath("$.servicos[1].aprovado").value(true));

        JsonNode r = resposta("OrcamentoAprovado");
        assertThat(r.get("sagaId").asString()).isEqualTo("saga-15");
        assertThat(r.at("/payload/servicos/0").asLong()).isEqualTo(2);
        assertThat(r.at("/payload/servicos").size()).isEqualTo(1);
        assertThat(r.at("/payload/valor").decimalValue()).isEqualByComparingTo("35");
    }

    @Test
    void aprovarSemCorpoAprovaTudoEDecisaoTardiaDa409() throws Exception {
        gerarOrcamento(16);
        mvc.perform(post("/ordensDeServico/16/aprovar"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalAprovado").value(225.0));
        mvc.perform(post("/ordensDeServico/16/aprovar")).andExpect(status().isConflict());
        mvc.perform(post("/ordensDeServico/16/recusar")).andExpect(status().isConflict());
    }

    @Test
    void validacoesDaAprovacao() throws Exception {
        gerarOrcamento(17);
        postJson("/ordensDeServico/17/aprovar", "{\"servicosAprovados\":[99]}").andExpect(status().isUnprocessableContent());
        postJson("/ordensDeServico/17/aprovar", "{\"servicosAprovados\":[-1]}").andExpect(status().isBadRequest());
        postJson("/ordensDeServico/17/recusar", "{\"motivo\":\"<script>\"}").andExpect(status().isBadRequest());
        mvc.perform(post("/ordensDeServico/999/aprovar")).andExpect(status().isNotFound());
        mvc.perform(get("/orcamentos/999")).andExpect(status().isNotFound());
    }

    @Test
    void recusar() throws Exception {
        gerarOrcamento(18);
        postJson("/ordensDeServico/18/recusar", "{\"motivo\":\"caro demais\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("RECUSADO"))
                .andExpect(jsonPath("$.motivo").value("caro demais"));
        assertThat(resposta("OrcamentoRecusado").at("/payload/motivo").asString()).isEqualTo("caro demais");
    }

    @Test
    void cancelarECompensacaoIdempotente() throws Exception {
        gerarOrcamento(19);
        comando("CancelarOrcamento", 19, "{\"motivo\":\"cliente desistiu\"}");
        comando("CancelarOrcamento", 19, "{\"motivo\":\"de novo\"}");
        comando("CancelarOrcamento", 990, "{}");

        mvc.perform(get("/orcamentos/19"))
                .andExpect(jsonPath("$.status").value("CANCELADO"))
                .andExpect(jsonPath("$.motivo").value("cliente desistiu"));
        assertThat(respostas("OrcamentoCancelado")).hasSize(3);
        mvc.perform(post("/ordensDeServico/19/aprovar")).andExpect(status().isConflict());
    }

    @Test
    void clienteSoVeOProprioOrcamento() throws Exception {
        gerarOrcamento(20);
        mvc.perform(get("/orcamentos/20").with(jwt().jwt(j -> j.claim("cpf", "12345678909"))
                        .authorities(new SimpleGrantedAuthority("ROLE_CLIENTE"))))
                .andExpect(status().isOk());
        mvc.perform(get("/orcamentos/20").with(jwt().jwt(j -> j.claim("cpf", "98765432100"))
                        .authorities(new SimpleGrantedAuthority("ROLE_CLIENTE"))))
                .andExpect(status().isNotFound());
        mvc.perform(post("/ordensDeServico/20/aprovar").with(jwt().authorities(new SimpleGrantedAuthority("ROLE_CLIENTE"))))
                .andExpect(status().isNotFound());
    }

    @Test
    void linkDoEmailAprovaSoOsMarcados() throws Exception {
        gerarOrcamento(21);
        String t = token.gerar(21L);

        mvc.perform(get("/aprovacao/21").param("token", t))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Troca de óleo")))
                .andExpect(content().string(containsString("R$ 225,00")));
        mvc.perform(get("/aprovacao/21").param("token", "x")).andExpect(status().isForbidden());
        mvc.perform(get("/aprovacao/22").param("token", t)).andExpect(status().isForbidden());
        mvc.perform(get("/aprovacao/999").param("token", token.gerar(999L))).andExpect(status().isNotFound());

        mvc.perform(post("/aprovacao/21").param("token", t).param("decisao", "aprovar").param("servicosAprovados", "1"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("R$ 190,00")));
        assertThat(resposta("OrcamentoAprovado").at("/payload/servicos").size()).isEqualTo(1);

        mvc.perform(get("/aprovacao/21").param("token", t)).andExpect(status().isConflict());
        mvc.perform(post("/aprovacao/21").param("token", t).param("servicosAprovados", "1")).andExpect(status().isConflict());
    }

    @Test
    void linkDoEmailRecusaEValidaSelecao() throws Exception {
        gerarOrcamento(23);
        String t = token.gerar(23L);
        mvc.perform(post("/aprovacao/23").param("token", "x")).andExpect(status().isForbidden());
        mvc.perform(post("/aprovacao/23").param("token", t)).andExpect(status().isUnprocessableContent());
        mvc.perform(post("/aprovacao/23").param("token", t).param("servicosAprovados", "99"))
                .andExpect(status().isUnprocessableContent());
        mvc.perform(post("/aprovacao/998").param("token", token.gerar(998L)).param("servicosAprovados", "1"))
                .andExpect(status().isNotFound());
        mvc.perform(post("/aprovacao/23").param("token", t).param("decisao", "recusar"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("recusado")));
        assertThat(respostas("OrcamentoRecusado")).hasSize(1);
    }
}
