package com.grupo52.billing.usecase;

import com.grupo52.billing.domain.Cliente;
import com.grupo52.billing.domain.Orcamento;
import com.grupo52.billing.domain.enums.StatusOrcamento;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.mail.javamail.JavaMailSender;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@SuppressWarnings("unchecked")
class NotificadorTest {

    private final ObjectProvider<JavaMailSender> provider = mock(ObjectProvider.class);
    private final JavaMailSender sender = mock(JavaMailSender.class);
    private final TokenAprovacao token = mock(TokenAprovacao.class);
    private final Notificador notificador = new Notificador(provider, new Documentos(), token, "https://api", "oficina@x.com");

    private static Orcamento orcamento(String email) {
        return Orcamento.builder().osId(9L).status(StatusOrcamento.AGUARDANDO_APROVACAO)
                .cliente(new Cliente("Ana", email, "1")).total(BigDecimal.TEN).build();
    }

    @Test
    void linkLevaOToken() {
        when(token.gerar(9L)).thenReturn("tk");
        assertThat(notificador.linkAprovacao(9L)).isEqualTo("https://api/aprovacao/9?token=tk");
    }

    @Test
    void semSmtpOuSemEmailNaoEnvia() {
        when(token.gerar(any())).thenReturn("tk");
        notificador.orcamento(orcamento("a@x.com"));
        when(provider.getIfAvailable()).thenReturn(sender);
        notificador.orcamento(orcamento(" "));
        notificador.orcamento(orcamento(null));
        verify(sender, never()).createMimeMessage();
    }

    @Test
    void falhaNoEnvioSoVaiParaOLog() {
        when(token.gerar(any())).thenReturn("tk");
        when(provider.getIfAvailable()).thenReturn(sender);
        when(sender.createMimeMessage()).thenThrow(new IllegalStateException("smtp fora"));
        notificador.orcamento(orcamento("a@x.com"));
        verify(sender).createMimeMessage();
    }
}
