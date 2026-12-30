package com.grupo52.billing.domain;

import com.grupo52.billing.domain.enums.StatusPagamento;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Entity
@Table(name = "pagamento")
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor
public class Pagamento {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    private Long osId;
    private Long orcamentoId;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    private StatusPagamento status;

    private BigDecimal valor;
    private String preferenciaId;
    private String link;
    private String mpPagamentoId;
    private String metodo;
    private String detalhe;
    private LocalDateTime expiraEm;
    private LocalDateTime criadoEm;
    private LocalDateTime atualizadoEm;

    @Version
    private Long versao;

    // as transições devolvem false quando não há nada a fazer, para o chamador não responder duas vezes
    public boolean confirmar(String mpPagamentoId, String metodo, LocalDateTime agora) {
        if (!emAberto()) return false;
        this.mpPagamentoId = mpPagamentoId;
        this.metodo = metodo;
        detalhe = null;
        return mudar(StatusPagamento.APROVADO, null, agora);
    }

    // recusado é só a última tentativa: o link continua valendo
    public boolean recusar(String mpPagamentoId, String detalhe, LocalDateTime agora) {
        if (!emAberto() || (status == StatusPagamento.RECUSADO && mpPagamentoId.equals(this.mpPagamentoId))) return false;
        this.mpPagamentoId = mpPagamentoId;
        return mudar(StatusPagamento.RECUSADO, detalhe, agora);
    }

    public boolean cancelar(String motivo, LocalDateTime agora) {
        if (!emAberto()) return false;
        return mudar(StatusPagamento.CANCELADO, motivo, agora);
    }

    // pagamento aprovado que chegou depois do cancelamento também é estornado
    public void aprovadoDepoisDeCancelado(String mpPagamentoId, String metodo) {
        this.mpPagamentoId = mpPagamentoId;
        this.metodo = metodo;
    }

    public boolean estornar(String motivo, LocalDateTime agora) {
        if (status == StatusPagamento.ESTORNADO) return false;
        return mudar(StatusPagamento.ESTORNADO, motivo, agora);
    }

    public boolean emAberto() {
        return status == StatusPagamento.PENDENTE || status == StatusPagamento.RECUSADO;
    }

    public boolean vencido(LocalDateTime agora) {
        return expiraEm != null && !agora.isBefore(expiraEm);
    }

    // o link venceu sem pagamento
    public void renovar(String preferenciaId, String link, LocalDateTime expiraEm, LocalDateTime agora) {
        this.preferenciaId = preferenciaId;
        this.link = link;
        this.expiraEm = expiraEm;
        detalhe = null;
        mudar(StatusPagamento.PENDENTE, null, agora);
    }

    private boolean mudar(StatusPagamento novo, String detalhe, LocalDateTime agora) {
        status = novo;
        if (detalhe != null) this.detalhe = detalhe.length() > 200 ? detalhe.substring(0, 200) : detalhe;
        atualizadoEm = agora;
        return true;
    }
}
