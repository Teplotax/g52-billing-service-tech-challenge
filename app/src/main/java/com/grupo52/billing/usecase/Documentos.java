package com.grupo52.billing.usecase;

import com.grupo52.billing.domain.NotaFiscal;
import com.grupo52.billing.domain.Orcamento;
import com.grupo52.billing.domain.OrcamentoItem;
import com.grupo52.billing.domain.OrcamentoServico;
import com.grupo52.billing.domain.Pagamento;
import com.openhtmltopdf.pdfboxout.PdfRendererBuilder;
import org.springframework.stereotype.Component;
import org.springframework.web.util.HtmlUtils;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;

// html do e-mail e do pdf; o pdf precisa de xhtml bem formado
@Component
public class Documentos {

    private static final Locale BR = Locale.forLanguageTag("pt-BR");
    private static final DateTimeFormatter DATA = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm");
    private static final String ESTILO = "<style>body{font-family:Arial,sans-serif;color:#222;}"
            + "h1{font-size:18px;}h2{font-size:14px;margin-top:20px;}"
            + "table{width:100%;border-collapse:collapse;margin-top:8px;}"
            + "th,td{border:1px solid #ccc;padding:6px;text-align:left;font-size:12px;}"
            + "th{background:#f2f2f2;}.total{font-weight:bold;}</style>";

    // link nulo é a versão do pdf, sem o botão
    public String orcamento(Orcamento o, String link) {
        StringBuilder sb = inicio("Orçamento - Ordem de Serviço #" + o.getOsId());
        cabecalho(sb, o);
        for (OrcamentoServico s : o.getServicos()) servico(sb, s);
        sb.append("<table><tr class=\"total\"><td>Total</td><td>").append(dinheiro(o.getTotal())).append("</td></tr></table>");
        if (link != null) {
            sb.append("<p style=\"text-align:center;margin-top:24px;\"><a href=\"").append(esc(link))
                    .append("\" style=\"background:#1a7f37;color:#fff;padding:12px 24px;text-decoration:none;border-radius:6px;\">")
                    .append("Revisar e aprovar serviços</a></p>")
                    .append("<p style=\"font-size:11px;color:#666;\">Este orçamento depende da sua aprovação. ")
                    .append("Você pode aprovar todos os serviços ou só alguns.</p>");
        }
        return sb.append("</body></html>").toString();
    }

    public String cobranca(Orcamento o, Pagamento p) {
        StringBuilder sb = inicio("Pagamento - Ordem de Serviço #" + o.getOsId());
        sb.append("<p>Olá, ").append(esc(o.getCliente().nome())).append(". O serviço do seu veículo está pronto. O total é de <strong>")
                .append(dinheiro(p.getValor())).append("</strong>, e a retirada é liberada depois do pagamento.</p>");
        if (p.getExpiraEm() != null) {
            sb.append("<p>O link vale até ").append(DATA.format(p.getExpiraEm())).append(" (UTC).</p>");
        }
        return sb.append("<p style=\"text-align:center;margin-top:24px;\"><a href=\"").append(esc(p.getLink()))
                .append("\" style=\"background:#009ee3;color:#fff;padding:12px 24px;text-decoration:none;border-radius:6px;\">")
                .append("Pagar com Mercado Pago</a></p></body></html>").toString();
    }

    public String notaFiscal(Orcamento o, NotaFiscal nf) {
        StringBuilder sb = inicio("Nota Fiscal " + nf.getNumero() + " - Ordem de Serviço #" + o.getOsId());
        sb.append("<p><strong>Emitida em:</strong> ").append(DATA.format(nf.getEmitidaEm())).append("</p>");
        cabecalho(sb, o);
        for (OrcamentoServico s : o.aprovados()) servico(sb, s);
        sb.append("<table><tr class=\"total\"><td>Total pago</td><td>").append(dinheiro(nf.getValor())).append("</td></tr></table>")
                .append("<p style=\"color:#888;font-size:10px;margin-top:32px;\">Documento fictício emitido para fins de demonstração.</p>");
        return sb.append("</body></html>").toString();
    }

    public byte[] pdf(String html) {
        try (ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            PdfRendererBuilder builder = new PdfRendererBuilder();
            builder.useFastMode();
            builder.withHtmlContent(html, null);
            builder.toStream(out);
            builder.run();
            return out.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException("falha ao gerar o pdf", e);
        }
    }

    static String dinheiro(BigDecimal valor) {
        return String.format(BR, "R$ %,.2f", valor == null ? BigDecimal.ZERO : valor);
    }

    private static StringBuilder inicio(String titulo) {
        return new StringBuilder("<html><head><meta charset=\"UTF-8\"/>").append(ESTILO).append("</head><body><h1>")
                .append(esc(titulo)).append("</h1>");
    }

    private static void cabecalho(StringBuilder sb, Orcamento o) {
        sb.append("<p><strong>Cliente:</strong> ").append(esc(o.getCliente().nome())).append("<br/>")
                .append("<strong>Documento:</strong> ").append(esc(o.getCliente().documento()));
        if (o.getVeiculo() != null) {
            sb.append("<br/><strong>Veículo:</strong> ").append(esc(o.getVeiculo().placa()));
            if (o.getVeiculo().modelo() != null) sb.append(" - ").append(esc(o.getVeiculo().modelo()));
            if (o.getVeiculo().ano() != null) sb.append(" (").append(o.getVeiculo().ano()).append(")");
        }
        sb.append("</p>");
    }

    private static void servico(StringBuilder sb, OrcamentoServico s) {
        sb.append("<h2>").append(esc(s.getNome())).append("</h2><table><tr><th>Item</th><th>Qtd.</th><th>Unitário</th><th>Total</th></tr>");
        if (s.getPrecoHoras() != null) {
            sb.append("<tr><td>Mão de obra (").append(s.getHorasTecnicas()).append(" h)</td><td>1</td><td>")
                    .append(dinheiro(s.getPrecoHoras())).append("</td><td>").append(dinheiro(s.getPrecoHoras())).append("</td></tr>");
        }
        List<OrcamentoItem> itens = s.getItens();
        for (OrcamentoItem i : itens) {
            sb.append("<tr><td>").append(esc(i.getNome() == null ? i.getSku() : i.getNome())).append("</td><td>")
                    .append(i.getQuantidade()).append("</td><td>").append(dinheiro(i.getPrecoUnitario())).append("</td><td>")
                    .append(dinheiro(i.total())).append("</td></tr>");
        }
        sb.append("<tr class=\"total\"><td colspan=\"3\">Subtotal</td><td>").append(dinheiro(s.getTotal())).append("</td></tr></table>");
    }

    static String esc(String valor) {
        return valor == null ? "" : HtmlUtils.htmlEscape(valor, "UTF-8");
    }
}
