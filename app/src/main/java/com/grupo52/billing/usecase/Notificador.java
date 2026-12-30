package com.grupo52.billing.usecase;

import com.grupo52.billing.domain.NotaFiscal;
import com.grupo52.billing.domain.Orcamento;
import com.grupo52.billing.domain.Pagamento;
import com.grupo52.billing.observability.EventosNegocio;
import com.grupo52.billing.observability.Rastreio;
import jakarta.mail.internet.MimeMessage;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Component;

// e-mails para o cliente. Sem smtp configurado, os links só vão para o log.
// Falha no envio não desfaz nada: o prazo da saga cobre o cliente que não recebeu
@Slf4j
@Component
public class Notificador {

    private final ObjectProvider<JavaMailSender> mailSender;
    private final Documentos documentos;
    private final TokenAprovacao token;
    private final String baseUrl;
    private final String remetente;

    public Notificador(ObjectProvider<JavaMailSender> mailSender, Documentos documentos, TokenAprovacao token,
                       @Value("${app.aprovacao.base-url:}") String baseUrl,
                       @Value("${app.email.remetente:oficina@teplocar.com.br}") String remetente) {
        this.mailSender = mailSender;
        this.documentos = documentos;
        this.token = token;
        this.baseUrl = baseUrl;
        this.remetente = remetente;
    }

    public String linkAprovacao(Long osId) {
        return baseUrl + "/aprovacao/" + osId + "?token=" + token.gerar(osId);
    }

    public void orcamento(Orcamento o) {
        String link = linkAprovacao(o.getOsId());
        log.info("orçamento da OS {} gerado: {}", o.getOsId(), link);
        enviar(o, "Orçamento - Ordem de Serviço #" + o.getOsId(), () -> documentos.orcamento(o, link),
                "orcamento-os-" + o.getOsId() + ".pdf", () -> documentos.orcamento(o, null));
    }

    public void cobranca(Orcamento o, Pagamento p) {
        log.info("cobrança da OS {} criada: {}", o.getOsId(), p.getLink());
        enviar(o, "Pagamento - Ordem de Serviço #" + o.getOsId(), () -> documentos.cobranca(o, p), null, null);
    }

    public void notaFiscal(Orcamento o, NotaFiscal nf) {
        log.info("nota fiscal {} da OS {} emitida", nf.getNumero(), o.getOsId());
        enviar(o, "Nota Fiscal - Ordem de Serviço #" + o.getOsId(), () -> documentos.notaFiscal(o, nf),
                "nota-fiscal-os-" + o.getOsId() + ".pdf", () -> documentos.notaFiscal(o, nf));
    }

    private void enviar(Orcamento o, String assunto, Html corpo, String anexo, Html pdf) {
        JavaMailSender sender = mailSender.getIfAvailable();
        String destinatario = o.getCliente().email();
        if (sender == null) return;
        if (destinatario == null || destinatario.isBlank()) {
            log.warn("cliente da OS {} sem e-mail, {} não enviado", o.getOsId(), assunto);
            return;
        }
        try {
            MimeMessage mensagem = sender.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(mensagem, true, "UTF-8");
            helper.setFrom(remetente);
            helper.setTo(destinatario);
            helper.setSubject(assunto);
            helper.setText(corpo.gerar(), true);
            if (anexo != null) helper.addAttachment(anexo, new ByteArrayResource(documentos.pdf(pdf.gerar())));
            sender.send(mensagem);
        } catch (Exception e) {
            log.error("falha ao enviar '{}' da OS {}", assunto, o.getOsId(), e);
            Rastreio.marcar(null, null, o.getOsId());
            EventosNegocio.integracaoFalha("EMAIL", assunto.split(" - ")[0], e);
        }
    }

    @FunctionalInterface
    private interface Html {
        String gerar();
    }
}
