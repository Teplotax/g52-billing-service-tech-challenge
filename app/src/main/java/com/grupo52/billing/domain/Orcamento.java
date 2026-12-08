package com.grupo52.billing.domain;

import com.grupo52.billing.domain.enums.StatusOrcamento;
import com.grupo52.billing.exception.ConflitoException;
import com.grupo52.billing.exception.RegraException;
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
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

@Entity
@Table(name = "orcamento")
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor
public class Orcamento {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    private Long osId;
    private String sagaId;
    private String correlationId;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    private StatusOrcamento status;

    @Embedded
    private Cliente cliente;

    @Embedded
    private Veiculo veiculo;

    private BigDecimal precoHora;
    private BigDecimal total;
    private BigDecimal totalAprovado;
    private String motivo;
    private LocalDateTime criadoEm;
    private LocalDateTime decididoEm;

    @Version
    private Long versao;

    @OneToMany(cascade = CascadeType.ALL, orphanRemoval = true)
    @JoinColumn(name = "orcamento_id", nullable = false)
    @OrderBy("id")
    @Builder.Default
    private List<OrcamentoServico> servicos = new ArrayList<>();

    // lista vazia ou nula aprova tudo, como na fase 3
    public void aprovar(Collection<Long> servicoIds, LocalDateTime agora) {
        exigirAguardando("aprovado");
        Set<Long> existentes = servicos.stream().map(OrcamentoServico::getServicoId).collect(Collectors.toSet());
        boolean todos = servicoIds == null || servicoIds.isEmpty();
        if (!todos && !existentes.containsAll(servicoIds)) {
            throw new RegraException("Serviço não pertence ao orçamento da OS #" + osId);
        }
        servicos.forEach(s -> s.decidir(todos || servicoIds.contains(s.getServicoId())));
        totalAprovado = servicos.stream().filter(OrcamentoServico::isAprovado)
                .map(OrcamentoServico::getTotal).reduce(BigDecimal.ZERO, BigDecimal::add);
        status = StatusOrcamento.APROVADO;
        decididoEm = agora;
    }

    public void recusar(String motivo, LocalDateTime agora) {
        exigirAguardando("recusado");
        servicos.forEach(s -> s.decidir(false));
        status = StatusOrcamento.RECUSADO;
        this.motivo = motivo;
        decididoEm = agora;
    }

    // compensação: idempotente e vale em qualquer estado
    public boolean cancelar(String motivo, LocalDateTime agora) {
        if (status == StatusOrcamento.CANCELADO) return false;
        status = StatusOrcamento.CANCELADO;
        this.motivo = motivo;
        if (decididoEm == null) decididoEm = agora;
        return true;
    }

    public List<OrcamentoServico> aprovados() {
        return servicos.stream().filter(OrcamentoServico::isAprovado).toList();
    }

    public boolean aguardando() {
        return status == StatusOrcamento.AGUARDANDO_APROVACAO;
    }

    // decisão tardia (já decidido ou cancelado pela saga) vira 409
    private void exigirAguardando(String acao) {
        if (!aguardando()) {
            throw new ConflitoException("Orçamento da OS #" + osId + " não pode ser " + acao + ": está " + status);
        }
    }
}
