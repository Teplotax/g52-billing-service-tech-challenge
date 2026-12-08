package com.grupo52.billing.domain;

import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

@Entity
@Table(name = "orcamento_servico")
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor
public class OrcamentoServico {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    // id do serviço no catálogo do Execution, o mesmo que volta no ReservarItens
    private Long servicoId;
    private String nome;
    private BigDecimal horasTecnicas;
    private BigDecimal precoHoras;
    private BigDecimal total;
    private Boolean aprovado;

    @OneToMany(cascade = CascadeType.ALL, orphanRemoval = true)
    @JoinColumn(name = "orcamento_servico_id", nullable = false)
    @OrderBy("id")
    @Builder.Default
    private List<OrcamentoItem> itens = new ArrayList<>();

    void decidir(boolean aprovado) {
        this.aprovado = aprovado;
    }

    public boolean isAprovado() {
        return Boolean.TRUE.equals(aprovado);
    }
}
