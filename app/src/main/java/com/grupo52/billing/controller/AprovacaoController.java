package com.grupo52.billing.controller;

import com.grupo52.billing.domain.enums.StatusOrcamento;
import com.grupo52.billing.dto.response.OrcamentoResponse;
import com.grupo52.billing.exception.ConflitoException;
import com.grupo52.billing.exception.NaoEncontradoException;
import com.grupo52.billing.exception.RegraException;
import com.grupo52.billing.usecase.OrcamentoUseCase;
import com.grupo52.billing.usecase.TokenAprovacao;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.util.HtmlUtils;

import java.math.BigDecimal;
import java.util.List;
import java.util.Locale;

// página aberta pelo link do e-mail do orçamento; sem login, vale o token
@RestController
@RequestMapping(value = "/aprovacao", produces = MediaType.TEXT_HTML_VALUE)
@RequiredArgsConstructor
public class AprovacaoController {

    private static final Locale BR = Locale.forLanguageTag("pt-BR");
    private static final String INVALIDO = "Link inválido ou expirado. Peça um novo orçamento à oficina.";

    private final OrcamentoUseCase useCase;
    private final TokenAprovacao token;

    @GetMapping("/{osId}")
    public ResponseEntity<String> pagina(@PathVariable Long osId, @RequestParam(defaultValue = "") String token) {
        if (!this.token.valido(osId, token)) return pagina(HttpStatus.FORBIDDEN, INVALIDO);
        OrcamentoResponse o;
        try {
            o = useCase.buscar(osId, false);
        } catch (NaoEncontradoException e) {
            return pagina(HttpStatus.NOT_FOUND, "Orçamento não encontrado.");
        }
        if (o.status() != StatusOrcamento.AGUARDANDO_APROVACAO) {
            return pagina(HttpStatus.CONFLICT, "O orçamento da OS #" + osId + " não está mais aguardando aprovação ("
                    + o.status() + ").");
        }
        // relativo para manter o prefixo do stage do api gateway
        StringBuilder sb = new StringBuilder("<h2>Orçamento da OS #").append(osId).append("</h2>")
                .append("<p>Marque os serviços que deseja aprovar.</p>")
                .append("<form method=\"post\" action=\"?token=").append(esc(token)).append("\">");
        for (OrcamentoResponse.Servico s : o.servicos()) {
            sb.append("<p><label><input type=\"checkbox\" name=\"servicosAprovados\" value=\"").append(s.servicoId())
                    .append("\" checked=\"checked\"/> ").append(esc(s.nome())).append(" - ")
                    .append(dinheiro(s.total())).append("</label></p>");
        }
        sb.append("<p><strong>Total do orçamento: ").append(dinheiro(o.total())).append("</strong></p>")
                .append("<button name=\"decisao\" value=\"aprovar\">Aprovar selecionados</button> ")
                .append("<button name=\"decisao\" value=\"recusar\">Recusar orçamento</button></form>");
        return pagina(HttpStatus.OK, sb.toString());
    }

    @PostMapping("/{osId}")
    public ResponseEntity<String> decidir(@PathVariable Long osId, @RequestParam(defaultValue = "") String token,
                                          @RequestParam(defaultValue = "aprovar") String decisao,
                                          @RequestParam(required = false) List<Long> servicosAprovados) {
        if (!this.token.valido(osId, token)) return pagina(HttpStatus.FORBIDDEN, INVALIDO);
        try {
            if ("recusar".equals(decisao)) {
                useCase.recusar(osId, "Recusado pelo cliente no link do e-mail", false);
                return pagina(HttpStatus.OK, "Orçamento da OS #" + osId + " recusado. A oficina vai entrar em contato.");
            }
            // aqui lista vazia não aprova tudo, é o cliente que desmarcou
            if (servicosAprovados == null || servicosAprovados.isEmpty()) {
                return pagina(HttpStatus.UNPROCESSABLE_CONTENT, "Selecione ao menos um serviço para aprovar.");
            }
            OrcamentoResponse o = useCase.aprovar(osId, servicosAprovados, false);
            return pagina(HttpStatus.OK, "Orçamento da OS #" + osId + " aprovado, no valor de " + dinheiro(o.totalAprovado())
                    + ". O link de pagamento chega por e-mail quando o serviço ficar pronto.");
        } catch (NaoEncontradoException e) {
            return pagina(HttpStatus.NOT_FOUND, "Orçamento não encontrado.");
        } catch (ConflitoException e) {
            return pagina(HttpStatus.CONFLICT, esc(e.getMessage()));
        } catch (RegraException e) {
            return pagina(HttpStatus.UNPROCESSABLE_CONTENT, esc(e.getMessage()));
        }
    }

    private static String esc(String valor) {
        return HtmlUtils.htmlEscape(valor, "UTF-8");
    }

    private static String dinheiro(BigDecimal valor) {
        return String.format(BR, "R$ %,.2f", valor == null ? BigDecimal.ZERO : valor);
    }

    private static ResponseEntity<String> pagina(HttpStatus status, String corpo) {
        return ResponseEntity.status(status)
                .body("<html><head><meta charset=\"UTF-8\"/><meta name=\"viewport\" content=\"width=device-width,initial-scale=1\"/></head>"
                        + "<body style=\"font-family:Arial,sans-serif;padding:32px 16px;color:#222;\">" + corpo + "</body></html>");
    }
}
