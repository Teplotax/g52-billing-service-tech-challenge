package com.grupo52.billing.usecase;

import com.grupo52.billing.gateway.ConfiguracaoGateway;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Base64;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class TokenAprovacaoTest {

    private static final Instant AGORA = Instant.parse("2026-12-07T10:00:00Z");

    private final ConfiguracaoGateway configuracao = mock(ConfiguracaoGateway.class);

    private TokenAprovacao token(Instant agora) {
        return new TokenAprovacao(configuracao, Clock.fixed(agora, ZoneOffset.UTC), 72);
    }

    @Test
    void validoAteExpirarESoParaAMesmaOs() {
        when(configuracao.valorOuCriar(eq(TokenAprovacao.CHAVE), any())).thenReturn("ab".repeat(32));
        String t = token(AGORA).gerar(7L);

        assertThat(token(AGORA).valido(7L, t)).isTrue();
        assertThat(token(AGORA).valido(8L, t)).isFalse();
        assertThat(token(AGORA.plusSeconds(73 * 3600)).valido(7L, t)).isFalse();
    }

    @Test
    void segredoLidoUmaVezSoEAdulteracaoRecusada() {
        when(configuracao.valorOuCriar(eq(TokenAprovacao.CHAVE), any())).thenReturn("cd".repeat(32));
        TokenAprovacao tk = token(AGORA);
        String t = tk.gerar(7L);
        String[] partes = new String(Base64.getUrlDecoder().decode(t), StandardCharsets.UTF_8).split(":");
        String adulterado = Base64.getUrlEncoder().withoutPadding()
                .encodeToString((partes[0] + ":" + (Long.parseLong(partes[1]) + 999) + ":" + partes[2]).getBytes(StandardCharsets.UTF_8));

        assertThat(tk.valido(7L, adulterado)).isFalse();
        assertThat(tk.valido(7L, "não é base64!")).isFalse();
        assertThat(tk.valido(7L, Base64.getUrlEncoder().encodeToString("7:x".getBytes(StandardCharsets.UTF_8)))).isFalse();
        assertThat(tk.valido(7L, Base64.getUrlEncoder().encodeToString("7:x:y".getBytes(StandardCharsets.UTF_8)))).isFalse();
        verify(configuracao, times(1)).valorOuCriar(any(), any());
    }
}
