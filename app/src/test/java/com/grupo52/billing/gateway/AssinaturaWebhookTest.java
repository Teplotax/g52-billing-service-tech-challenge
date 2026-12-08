package com.grupo52.billing.gateway;

import com.grupo52.billing.gateway.mercadopago.AssinaturaWebhook;
import org.junit.jupiter.api.Test;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.util.HexFormat;

import static org.assertj.core.api.Assertions.assertThat;

class AssinaturaWebhookTest {

    private final AssinaturaWebhook assinatura = new AssinaturaWebhook("segredo");

    private static String hmac(String manifesto) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec("segredo".getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        return HexFormat.of().formatHex(mac.doFinal(manifesto.getBytes(StandardCharsets.UTF_8)));
    }

    @Test
    void conferePeloManifestoDaDocumentacao() throws Exception {
        String v1 = hmac("id:abc123;request-id:req-1;ts:1704908010;");
        assertThat(assinatura.valida("ts=1704908010,v1=" + v1, "req-1", "ABC123")).isTrue();
        assertThat(assinatura.valida(" ts=1704908010 , v1=" + v1.toUpperCase(), "req-1", "abc123")).isTrue();
        assertThat(assinatura.valida("ts=1704908011,v1=" + v1, "req-1", "abc123")).isFalse();
        assertThat(assinatura.valida("ts=1704908010,v1=" + v1, "req-2", "abc123")).isFalse();
    }

    @Test
    void partesAusentesSaemDoManifesto() throws Exception {
        assertThat(assinatura.valida("ts=1,v1=" + hmac("ts:1;"), null, " ")).isTrue();
        assertThat(assinatura.valida("ts=1,v1=" + hmac("request-id:r;ts:1;"), "r", null)).isTrue();
    }

    @Test
    void cabecalhoMalFormadoOuSemSegredo() {
        assertThat(assinatura.valida(null, "r", "1")).isFalse();
        assertThat(assinatura.valida("v1=abc", "r", "1")).isFalse();
        assertThat(assinatura.valida("ts=1", "r", "1")).isFalse();
        assertThat(assinatura.valida("lixo,ts=1", "r", "1")).isFalse();
        assertThat(new AssinaturaWebhook("").valida("ts=1,v1=x", "r", "1")).isFalse();
    }
}
