package com.grupo52.billing.integracao;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.grupo52.billing.messaging.Despachante;
import com.grupo52.billing.messaging.OutboxMensagem;
import com.grupo52.billing.messaging.OutboxRepository;
import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;

import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.options;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

// h2 com as migrations reais e o mercado pago no wiremock; as tabelas são limpas antes de cada teste
@SpringBootTest
@AutoConfigureMockMvc
abstract class IntegracaoBase {

    static final WireMockServer MP = new WireMockServer(options().dynamicPort());
    static final String SEGREDO_WEBHOOK = "segredo-de-teste";

    static {
        MP.start();
    }

    @DynamicPropertySource
    static void mercadoPago(DynamicPropertyRegistry r) {
        r.add("app.mercadopago.base-url", MP::baseUrl);
    }

    @Autowired
    protected MockMvc mvc;

    @Autowired
    protected Despachante despachante;

    @Autowired
    protected OutboxRepository outbox;

    @Autowired
    protected JdbcTemplate jdbc;

    @Autowired
    protected ObjectMapper json;

    @MockitoBean
    protected JavaMailSender mail;

    @BeforeEach
    void limpar() {
        for (String t : List.of("estorno", "pagamento", "nota_fiscal", "orcamento_item", "orcamento_servico", "orcamento",
                "notificacao_mercado_pago", "outbox", "mensagem_processada")) {
            jdbc.update("delete from " + t);
        }
        MP.resetAll();
        when(mail.createMimeMessage()).thenAnswer(i -> new MimeMessage((Session) null));
    }

    protected String envelope(String messageId, String tipo, long osId, String payload) {
        return """
                {"messageId":"%s","type":"%s","sagaId":"saga-%d","osId":%d,"correlationId":"corr-%d",
                 "occurredAt":"2026-12-07T10:00:00Z","producer":"os-service","payload":%s}
                """.formatted(messageId, tipo, osId, osId, osId, payload);
    }

    // devolve o messageId usado
    protected String comando(String tipo, long osId, String payload) {
        String id = UUID.randomUUID().toString();
        despachante.processar(envelope(id, tipo, osId, payload), 1);
        return id;
    }

    protected List<JsonNode> respostas(String tipo) {
        return outbox.findAll().stream()
                .sorted(Comparator.comparing(OutboxMensagem::getCriadoEm))
                .filter(o -> o.getTipo().equals(tipo))
                .map(o -> json.readTree(o.getCorpo()))
                .toList();
    }

    protected JsonNode resposta(String tipo) {
        List<JsonNode> lista = respostas(tipo);
        return lista.getLast();
    }

    protected void gerarOrcamento(long osId) {
        comando("GerarOrcamento", osId, """
                {"cliente":{"nome":"Ana Souza","email":"ana@email.com","documento":"12345678909"},
                 "veiculo":{"placa":"ABC1D23","modeloId":7,"modelo":"Onix","ano":2020},
                 "precoHora":70.00,
                 "servicos":[
                   {"servicoId":1,"nome":"Troca de óleo","horasTecnicas":1.0,"precoHoras":70.00,"total":190.00,
                    "itens":[{"sku":"OLEO-5W30","nome":"Óleo 5W30","tipo":"INSUMO","quantidade":4,"precoUnitario":30.00}]},
                   {"servicoId":2,"nome":"Alinhamento","horasTecnicas":0.5,"precoHoras":35.00,"itens":[]}]}
                """);
    }

    protected ResultActions postJson(String url, String corpo) throws Exception {
        return mvc.perform(post(url).contentType(MediaType.APPLICATION_JSON).content(corpo));
    }

    protected static String assinatura(String dataId, String requestId, String ts) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(SEGREDO_WEBHOOK.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            String manifesto = "id:" + dataId + ";request-id:" + requestId + ";ts:" + ts + ";";
            return "ts=" + ts + ",v1=" + HexFormat.of().formatHex(mac.doFinal(manifesto.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
