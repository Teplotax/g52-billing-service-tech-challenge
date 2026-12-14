package com.grupo52.billing.dto.evento;

import com.grupo52.billing.domain.Estorno;
import com.grupo52.billing.domain.NotaFiscal;
import com.grupo52.billing.domain.Orcamento;
import com.grupo52.billing.domain.OrcamentoServico;
import com.grupo52.billing.domain.Pagamento;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

// tipos e payloads das respostas para o orquestrador (docs/arquitetura/mensagens.md)
public final class Eventos {

    public static final String ORCAMENTO_GERADO = "OrcamentoGerado";
    public static final String ORCAMENTO_APROVADO = "OrcamentoAprovado";
    public static final String ORCAMENTO_RECUSADO = "OrcamentoRecusado";
    public static final String ORCAMENTO_CANCELADO = "OrcamentoCancelado";
    public static final String COBRANCA_CRIADA = "CobrancaCriada";
    public static final String COBRANCA_FALHOU = "CobrancaFalhou";
    public static final String COBRANCA_CANCELADA = "CobrancaCancelada";
    public static final String PAGAMENTO_CONFIRMADO = "PagamentoConfirmado";
    public static final String PAGAMENTO_RECUSADO = "PagamentoRecusado";
    public static final String PAGAMENTO_ESTORNADO = "PagamentoEstornado";
    public static final String NOTA_FISCAL_EMITIDA = "NotaFiscalEmitida";

    private Eventos() {}

    public record ServicoResumo(Long servicoId, String nome, BigDecimal total) {
        static ServicoResumo of(OrcamentoServico s) {
            return new ServicoResumo(s.getServicoId(), s.getNome(), s.getTotal());
        }
    }

    public record OrcamentoGerado(Long orcamentoId, BigDecimal total, List<ServicoResumo> servicos) {}

    public record OrcamentoAprovado(Long orcamentoId, List<Long> servicos, BigDecimal valor) {}

    public record CobrancaCriada(Long pagamentoId, BigDecimal valor, String link, LocalDateTime expiraEm) {}

    public record PagamentoConfirmado(Long pagamentoId, String mpPagamentoId, BigDecimal valor, String metodo) {}

    public record PagamentoRecusado(String mpPagamentoId, String motivo) {}

    public record PagamentoEstornado(BigDecimal valor, String mpEstornoId) {}

    public record NotaFiscalEmitida(String numero, BigDecimal valor) {}

    public static OrcamentoGerado orcamentoGerado(Orcamento o) {
        return new OrcamentoGerado(o.getId(), o.getTotal(), o.getServicos().stream().map(ServicoResumo::of).toList());
    }

    public static OrcamentoAprovado orcamentoAprovado(Orcamento o) {
        return new OrcamentoAprovado(o.getId(), o.aprovados().stream().map(OrcamentoServico::getServicoId).toList(),
                o.getTotalAprovado());
    }

    public static Map<String, Object> motivo(String motivo) {
        Map<String, Object> m = new HashMap<>();
        if (motivo != null) m.put("motivo", motivo);
        return m;
    }

    public static CobrancaCriada cobrancaCriada(Pagamento p) {
        return new CobrancaCriada(p.getId(), p.getValor(), p.getLink(), p.getExpiraEm());
    }

    public static PagamentoConfirmado pagamentoConfirmado(Pagamento p) {
        return new PagamentoConfirmado(p.getId(), p.getMpPagamentoId(), p.getValor(), p.getMetodo());
    }

    public static PagamentoEstornado pagamentoEstornado(Estorno e) {
        return e == null ? new PagamentoEstornado(BigDecimal.ZERO, null) : new PagamentoEstornado(e.getValor(), e.getMpEstornoId());
    }

    public static NotaFiscalEmitida notaFiscalEmitida(NotaFiscal nf) {
        return new NotaFiscalEmitida(nf.getNumero(), nf.getValor());
    }
}
