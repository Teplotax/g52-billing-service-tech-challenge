package com.grupo52.billing.dto.response;

import com.grupo52.billing.domain.Estorno;
import com.grupo52.billing.domain.Pagamento;
import com.grupo52.billing.domain.enums.StatusPagamento;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

public record PagamentoResponse(Long id, Long osId, StatusPagamento status, BigDecimal valor, String link,
                                String mpPagamentoId, String metodo, String detalhe, LocalDateTime expiraEm,
                                LocalDateTime criadoEm, LocalDateTime atualizadoEm, List<EstornoResponse> estornos) {

    public record EstornoResponse(String mpEstornoId, BigDecimal valor, String motivo, LocalDateTime criadoEm) {
        static EstornoResponse of(Estorno e) {
            return new EstornoResponse(e.getMpEstornoId(), e.getValor(), e.getMotivo(), e.getCriadoEm());
        }
    }

    public static PagamentoResponse of(Pagamento p, List<Estorno> estornos) {
        return new PagamentoResponse(p.getId(), p.getOsId(), p.getStatus(), p.getValor(), p.getLink(), p.getMpPagamentoId(),
                p.getMetodo(), p.getDetalhe(), p.getExpiraEm(), p.getCriadoEm(), p.getAtualizadoEm(),
                estornos.stream().map(EstornoResponse::of).toList());
    }
}
