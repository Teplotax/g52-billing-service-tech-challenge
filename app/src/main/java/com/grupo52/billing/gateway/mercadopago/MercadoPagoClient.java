package com.grupo52.billing.gateway.mercadopago;

import com.grupo52.billing.observability.EventosNegocio;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import tools.jackson.databind.JsonNode;

import java.math.BigDecimal;
import java.net.http.HttpClient;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

// checkout pro, consulta de pagamento e estorno (ADR-013)
@Slf4j
@Component
public class MercadoPagoClient {

    private static final DateTimeFormatter DATA = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSSxxx").withZone(ZoneOffset.UTC);

    private final RestClient http;

    public MercadoPagoClient(@Value("${app.mercadopago.base-url}") String baseUrl,
                             @Value("${app.mercadopago.access-token:}") String accessToken) {
        // http/1.1 fixo: o upgrade para h2c em http puro quebra com alguns servidores (wiremock nos testes)
        JdkClientHttpRequestFactory fabrica = new JdkClientHttpRequestFactory(HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1).connectTimeout(Duration.ofSeconds(5)).build());
        fabrica.setReadTimeout(Duration.ofSeconds(15));
        this.http = RestClient.builder()
                .baseUrl(baseUrl)
                .requestFactory(fabrica)
                .defaultHeader("Authorization", "Bearer " + accessToken)
                .build();
    }

    // a chave de idempotência é o messageId do comando: reenvio não gera outra cobrança
    public Preferencia criarPreferencia(Long osId, String titulo, BigDecimal valor, String email,
                                        String notificationUrl, Instant expira, String chave) {
        Map<String, Object> corpo = new HashMap<>();
        corpo.put("items", List.of(Map.of("id", "OS-" + osId, "title", titulo, "quantity", 1,
                "currency_id", "BRL", "unit_price", valor)));
        if (email != null && !email.isBlank()) corpo.put("payer", Map.of("email", email));
        corpo.put("external_reference", String.valueOf(osId));
        if (notificationUrl != null) corpo.put("notification_url", notificationUrl);
        corpo.put("expires", true);
        corpo.put("expiration_date_to", DATA.format(expira));
        corpo.put("statement_descriptor", "TEPLOCAR");

        JsonNode r = chamar("criar preferência", () -> http.post().uri("/checkout/preferences")
                .header("X-Idempotency-Key", chave)
                .contentType(MediaType.APPLICATION_JSON).body(corpo)
                .retrieve().body(JsonNode.class));
        return new Preferencia(texto(r, "id"), texto(r, "init_point"));
    }

    // vence a preferência na hora, o link deixa de aceitar pagamento
    public void expirarPreferencia(String preferenciaId, Instant agora) {
        chamar("expirar preferência", () -> http.put().uri("/checkout/preferences/{id}", preferenciaId)
                .contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("expires", true, "expiration_date_to", DATA.format(agora)))
                .retrieve().body(JsonNode.class));
    }

    public PagamentoMp consultarPagamento(String id) {
        return pagamento(chamar("consultar pagamento", () -> http.get().uri("/v1/payments/{id}", id)
                .retrieve().body(JsonNode.class)));
    }

    // mais recentes primeiro
    public List<PagamentoMp> pagamentosDaOs(Long osId) {
        JsonNode r = chamar("buscar pagamentos", () -> http.get()
                .uri(u -> u.path("/v1/payments/search").queryParam("external_reference", osId)
                        .queryParam("sort", "date_created").queryParam("criteria", "desc").build())
                .retrieve().body(JsonNode.class));
        List<PagamentoMp> lista = new ArrayList<>();
        if (r != null && r.has("results")) r.get("results").forEach(p -> lista.add(pagamento(p)));
        return lista;
    }

    // estorno total
    public EstornoMp estornar(String pagamentoId, String chave) {
        JsonNode r = chamar("estornar pagamento", () -> http.post().uri("/v1/payments/{id}/refunds", pagamentoId)
                .header("X-Idempotency-Key", chave)
                .contentType(MediaType.APPLICATION_JSON).body(Map.of())
                .retrieve().body(JsonNode.class));
        return new EstornoMp(texto(r, "id"), r != null && r.hasNonNull("amount") ? r.get("amount").decimalValue() : null);
    }

    private static <T> T chamar(String operacao, Supplier<T> chamada) {
        try {
            return chamada.get();
        } catch (RestClientResponseException e) {
            EventosNegocio.integracaoFalha("MERCADO_PAGO", operacao, e);
            HttpStatusCode s = e.getStatusCode();
            boolean tecnico = s.is5xxServerError() || s.value() == 429;
            throw new MercadoPagoException("mercado pago respondeu " + s.value() + " ao " + operacao + ": "
                    + e.getResponseBodyAsString(), tecnico, e);
        } catch (RestClientException e) {
            EventosNegocio.integracaoFalha("MERCADO_PAGO", operacao, e);
            throw new MercadoPagoException("falha ao " + operacao + " no mercado pago: " + e.getMessage(), true, e);
        }
    }

    private static PagamentoMp pagamento(JsonNode p) {
        String ref = texto(p, "external_reference");
        Long osId = null;
        try {
            if (ref != null) osId = Long.valueOf(ref);
        } catch (NumberFormatException e) {
            log.warn("external_reference fora do padrão: {}", ref);
        }
        String criado = texto(p, "date_created");
        BigDecimal valor = p.hasNonNull("transaction_amount") ? p.get("transaction_amount").decimalValue() : null;
        return new PagamentoMp(texto(p, "id"), texto(p, "status"), texto(p, "status_detail"), osId, valor,
                texto(p, "payment_method_id"), criado == null ? null : OffsetDateTime.parse(criado).toInstant());
    }

    private static String texto(JsonNode n, String campo) {
        return n != null && n.hasNonNull(campo) ? n.get(campo).asString() : null;
    }
}
