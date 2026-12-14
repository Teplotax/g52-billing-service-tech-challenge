package com.grupo52.billing.dto.evento;

import com.grupo52.billing.domain.Cliente;
import com.grupo52.billing.domain.Veiculo;

import java.math.BigDecimal;
import java.util.List;

// payload do comando: cliente e veículo do OS Service, servicos e precoHora repassados do DiagnosticoConcluido
public record GerarOrcamento(Cliente cliente, Veiculo veiculo, List<Servico> servicos, BigDecimal precoHora) {

    public record Servico(Long servicoId, String nome, BigDecimal horasTecnicas, BigDecimal precoHoras,
                          List<Item> itens, BigDecimal total) {}

    public record Item(String sku, String nome, String tipo, Integer quantidade, BigDecimal precoUnitario) {}
}
