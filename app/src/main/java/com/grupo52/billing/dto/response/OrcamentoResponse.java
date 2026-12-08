package com.grupo52.billing.dto.response;

import com.grupo52.billing.domain.Cliente;
import com.grupo52.billing.domain.Orcamento;
import com.grupo52.billing.domain.OrcamentoItem;
import com.grupo52.billing.domain.OrcamentoServico;
import com.grupo52.billing.domain.Veiculo;
import com.grupo52.billing.domain.enums.StatusOrcamento;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

public record OrcamentoResponse(Long id, Long osId, StatusOrcamento status, Cliente cliente, Veiculo veiculo,
                                BigDecimal precoHora, BigDecimal total, BigDecimal totalAprovado, String motivo,
                                LocalDateTime criadoEm, LocalDateTime decididoEm, List<Servico> servicos) {

    public record Servico(Long servicoId, String nome, BigDecimal horasTecnicas, BigDecimal precoHoras,
                          BigDecimal total, Boolean aprovado, List<Item> itens) {
        static Servico of(OrcamentoServico s) {
            return new Servico(s.getServicoId(), s.getNome(), s.getHorasTecnicas(), s.getPrecoHoras(), s.getTotal(),
                    s.getAprovado(), s.getItens().stream().map(Item::of).toList());
        }
    }

    public record Item(String sku, String nome, String tipo, Integer quantidade, BigDecimal precoUnitario) {
        static Item of(OrcamentoItem i) {
            return new Item(i.getSku(), i.getNome(), i.getTipo(), i.getQuantidade(), i.getPrecoUnitario());
        }
    }

    public static OrcamentoResponse of(Orcamento o) {
        return new OrcamentoResponse(o.getId(), o.getOsId(), o.getStatus(), o.getCliente(), o.getVeiculo(), o.getPrecoHora(),
                o.getTotal(), o.getTotalAprovado(), o.getMotivo(), o.getCriadoEm(), o.getDecididoEm(),
                o.getServicos().stream().map(Servico::of).toList());
    }
}
