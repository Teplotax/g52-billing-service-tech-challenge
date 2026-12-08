package com.grupo52.billing.gateway.mercadopago;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.Locale;

// x-signature do mercado pago: "ts=...,v1=..." com hmac-sha256 do manifesto
// id:{data.id};request-id:{x-request-id};ts:{ts}; (parte ausente fica de fora)
@Component
public class AssinaturaWebhook {

    private final byte[] segredo;

    public AssinaturaWebhook(@Value("${app.mercadopago.webhook-secret:}") String segredo) {
        this.segredo = segredo.getBytes(StandardCharsets.UTF_8);
    }

    public boolean valida(String assinatura, String requestId, String dataId) {
        if (segredo.length == 0 || assinatura == null) return false;
        String ts = null;
        String v1 = null;
        for (String parte : assinatura.split(",")) {
            String[] kv = parte.trim().split("=", 2);
            if (kv.length != 2) continue;
            if ("ts".equals(kv[0])) ts = kv[1];
            if ("v1".equals(kv[0])) v1 = kv[1];
        }
        if (ts == null || v1 == null) return false;
        String esperado = assinar(manifesto(dataId, requestId, ts));
        return MessageDigest.isEqual(esperado.getBytes(StandardCharsets.UTF_8), v1.toLowerCase(Locale.ROOT).getBytes(StandardCharsets.UTF_8));
    }

    static String manifesto(String dataId, String requestId, String ts) {
        StringBuilder sb = new StringBuilder();
        // id alfanumérico entra em minúsculas
        if (dataId != null && !dataId.isBlank()) sb.append("id:").append(dataId.toLowerCase(Locale.ROOT)).append(';');
        if (requestId != null && !requestId.isBlank()) sb.append("request-id:").append(requestId).append(';');
        return sb.append("ts:").append(ts).append(';').toString();
    }

    String assinar(String manifesto) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(segredo, "HmacSHA256"));
            return HexFormat.of().formatHex(mac.doFinal(manifesto.getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("falha ao validar a assinatura do webhook", e);
        }
    }
}
