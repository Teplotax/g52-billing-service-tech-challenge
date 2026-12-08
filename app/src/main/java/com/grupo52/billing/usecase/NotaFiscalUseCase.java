package com.grupo52.billing.usecase;

import com.grupo52.billing.domain.NotaFiscal;
import com.grupo52.billing.domain.Orcamento;
import com.grupo52.billing.domain.Pagamento;
import com.grupo52.billing.domain.enums.StatusPagamento;
import com.grupo52.billing.dto.evento.Eventos;
import com.grupo52.billing.gateway.NotaFiscalRepository;
import com.grupo52.billing.gateway.OrcamentoRepository;
import com.grupo52.billing.gateway.PagamentoRepository;
import com.grupo52.billing.messaging.Comando;
import com.grupo52.billing.messaging.Processadas;
import com.grupo52.billing.messaging.Respostas;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDateTime;

// entrega do veículo; sem compensação, só reenvio
@Slf4j
@Service
@RequiredArgsConstructor
public class NotaFiscalUseCase {

    private final NotaFiscalRepository notas;
    private final OrcamentoRepository orcamentos;
    private final PagamentoRepository pagamentos;
    private final Processadas processadas;
    private final Respostas respostas;
    private final Notificador notificador;
    private final Clock clock;

    @Transactional
    public void emitir(Comando c) {
        processadas.registrar(c);
        Orcamento o = orcamentos.findByOsId(c.osId()).orElse(null);
        if (o == null) {
            log.error("EmitirNotaFiscal da OS {} sem orçamento, descartado", c.osId());
            return;
        }
        NotaFiscal nf = notas.findByOsId(c.osId()).orElse(null);
        boolean nova = nf == null;
        if (nova) {
            LocalDateTime agora = LocalDateTime.now(clock);
            nf = notas.save(NotaFiscal.builder()
                    .osId(c.osId())
                    .numero("NF-%d-%06d".formatted(agora.getYear(), c.osId()))
                    .valor(valorPago(o))
                    .emitidaEm(agora)
                    .build());
        }
        respostas.enviar(o, Eventos.NOTA_FISCAL_EMITIDA, Eventos.notaFiscalEmitida(nf));
        if (nova) {
            NotaFiscal emitida = nf;
            Orcamento carregado = OrcamentoUseCase.inicializado(o);
            DepoisDoCommit.executar(() -> notificador.notaFiscal(carregado, emitida));
        }
    }

    private BigDecimal valorPago(Orcamento o) {
        return pagamentos.findByOsId(o.getOsId())
                .filter(p -> p.getStatus() == StatusPagamento.APROVADO)
                .map(Pagamento::getValor)
                .orElse(o.getTotalAprovado() != null ? o.getTotalAprovado() : BigDecimal.ZERO);
    }
}
