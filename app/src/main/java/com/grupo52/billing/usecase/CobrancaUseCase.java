package com.grupo52.billing.usecase;

import com.grupo52.billing.config.ClienteAutenticado;
import com.grupo52.billing.domain.Estorno;
import com.grupo52.billing.domain.NotificacaoMercadoPago;
import com.grupo52.billing.domain.Orcamento;
import com.grupo52.billing.domain.Pagamento;
import com.grupo52.billing.domain.enums.StatusOrcamento;
import com.grupo52.billing.domain.enums.StatusPagamento;
import com.grupo52.billing.dto.evento.Eventos;
import com.grupo52.billing.dto.response.PagamentoResponse;
import com.grupo52.billing.exception.NaoEncontradoException;
import com.grupo52.billing.gateway.EstornoRepository;
import com.grupo52.billing.gateway.NotificacaoRepository;
import com.grupo52.billing.gateway.OrcamentoRepository;
import com.grupo52.billing.gateway.PagamentoRepository;
import com.grupo52.billing.gateway.mercadopago.EstornoMp;
import com.grupo52.billing.gateway.mercadopago.MercadoPagoClient;
import com.grupo52.billing.gateway.mercadopago.MercadoPagoException;
import com.grupo52.billing.gateway.mercadopago.PagamentoMp;
import com.grupo52.billing.gateway.mercadopago.Preferencia;
import com.grupo52.billing.messaging.Comando;
import com.grupo52.billing.messaging.MensagemDuplicada;
import com.grupo52.billing.messaging.Processadas;
import com.grupo52.billing.messaging.Respostas;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

// cobrança no mercado pago. As chamadas externas ficam fora da transação do banco;
// a gravação e a resposta da saga vão juntas depois que o mercado pago respondeu
@Slf4j
@Service
public class CobrancaUseCase {

    private final PagamentoRepository pagamentos;
    private final OrcamentoRepository orcamentos;
    private final EstornoRepository estornos;
    private final NotificacaoRepository notificacoes;
    private final MercadoPagoClient mp;
    private final Processadas processadas;
    private final Respostas respostas;
    private final Notificador notificador;
    private final TransactionTemplate tx;
    private final Clock clock;
    private final Duration validade;
    private final String notificationUrl;
    private final int maxRecebimentos;

    public CobrancaUseCase(PagamentoRepository pagamentos, OrcamentoRepository orcamentos, EstornoRepository estornos,
                           NotificacaoRepository notificacoes, MercadoPagoClient mp, Processadas processadas,
                           Respostas respostas, Notificador notificador, TransactionTemplate tx, Clock clock,
                           @Value("${app.mercadopago.validade-horas:24}") long validadeHoras,
                           @Value("${app.aprovacao.base-url:}") String baseUrl,
                           @Value("${app.filas.max-recebimentos:5}") int maxRecebimentos) {
        this.pagamentos = pagamentos;
        this.orcamentos = orcamentos;
        this.estornos = estornos;
        this.notificacoes = notificacoes;
        this.mp = mp;
        this.processadas = processadas;
        this.respostas = respostas;
        this.notificador = notificador;
        this.tx = tx;
        this.clock = clock;
        this.validade = Duration.ofHours(validadeHoras);
        // o mercado pago só aceita url pública; no local fica sem e-mail de notificação, vale a consulta periódica
        this.notificationUrl = baseUrl.startsWith("https://") ? baseUrl + "/webhooks/mercadopago" : null;
        this.maxRecebimentos = maxRecebimentos;
    }

    // passo 6 da saga. Erro técnico devolve a mensagem para a fila; no último recebimento antes da dlq vira CobrancaFalhou
    public void criar(Comando c, BigDecimal valorPedido, int tentativa) {
        naoProcessada(c);
        Optional<Pagamento> existente = pagamentos.findByOsId(c.osId());
        if (existente.isPresent()) {
            Pagamento p = existente.get();
            if (p.getStatus() == StatusPagamento.PENDENTE || p.getStatus() == StatusPagamento.APROVADO) {
                responder(c, Eventos.COBRANCA_CRIADA, Eventos.cobrancaCriada(p));
            } else {
                responder(c, Eventos.COBRANCA_FALHOU, Eventos.motivo("Cobrança da OS já foi encerrada: " + p.getStatus()));
            }
            return;
        }
        Orcamento o = orcamentos.findByOsId(c.osId()).orElse(null);
        if (o == null || o.getStatus() != StatusOrcamento.APROVADO) {
            responder(c, Eventos.COBRANCA_FALHOU, Eventos.motivo("Orçamento da OS não está aprovado"));
            return;
        }
        BigDecimal valor = valorPedido != null ? valorPedido : o.getTotalAprovado();
        if (valor == null || valor.signum() <= 0) {
            responder(c, Eventos.COBRANCA_FALHOU, Eventos.motivo("Valor da cobrança inválido"));
            return;
        }

        Instant expira = clock.instant().plus(validade);
        Preferencia pref;
        try {
            pref = mp.criarPreferencia(c.osId(), "Ordem de Serviço #" + c.osId(), valor, o.getCliente().email(),
                    notificationUrl, expira, c.messageId());
        } catch (MercadoPagoException e) {
            if (e.isTecnico() && tentativa < maxRecebimentos) throw e;
            log.error("cobrança da OS {} falhou na tentativa {}", c.osId(), tentativa, e);
            responder(c, Eventos.COBRANCA_FALHOU, Eventos.motivo("Mercado Pago indisponível ou recusou a cobrança"));
            return;
        }

        LocalDateTime agora = LocalDateTime.now(clock);
        Pagamento p = Pagamento.builder()
                .osId(c.osId())
                .orcamentoId(o.getId())
                .status(StatusPagamento.PENDENTE)
                .valor(valor)
                .preferenciaId(pref.id())
                .link(pref.link())
                .expiraEm(LocalDateTime.ofInstant(expira, ZoneOffset.UTC))
                .criadoEm(agora)
                .atualizadoEm(agora)
                .build();
        tx.executeWithoutResult(s -> {
            processadas.registrar(c);
            pagamentos.save(p);
            respostas.enviar(c, Eventos.COBRANCA_CRIADA, Eventos.cobrancaCriada(p));
        });
        notificador.cobranca(o, p);
    }

    // compensação do passo 6; se o pagamento já tinha sido aprovado, estorna
    public void cancelar(Comando c, String motivo) {
        encerrar(c, motivo, Eventos.COBRANCA_CANCELADA);
    }

    // compensação depois do pagamento
    public void estornar(Comando c, String motivo) {
        encerrar(c, motivo, Eventos.PAGAMENTO_ESTORNADO);
    }

    private void encerrar(Comando c, String motivo, String respostaSemPagamento) {
        naoProcessada(c);
        Pagamento p = pagamentos.findByOsId(c.osId()).orElse(null);
        if (p == null || p.getStatus() == StatusPagamento.CANCELADO) {
            responder(c, respostaSemPagamento, Eventos.PAGAMENTO_ESTORNADO.equals(respostaSemPagamento)
                    ? Eventos.pagamentoEstornado(null) : Eventos.motivo(motivo));
            return;
        }
        if (p.getStatus() == StatusPagamento.ESTORNADO) {
            responder(c, Eventos.PAGAMENTO_ESTORNADO, Eventos.pagamentoEstornado(ultimoEstorno(p)));
            return;
        }
        String pago = p.getStatus() == StatusPagamento.APROVADO ? p.getMpPagamentoId() : aprovadoNoMp(p);
        if (pago != null) {
            EstornoMp e = mp.estornar(pago, c.messageId());
            tx.executeWithoutResult(s -> {
                processadas.registrar(c);
                Pagamento atual = pagamentos.findById(p.getId()).orElseThrow();
                Estorno estorno = registrarEstorno(atual, pago, e, motivo);
                respostas.enviar(c, Eventos.PAGAMENTO_ESTORNADO, Eventos.pagamentoEstornado(estorno));
            });
            return;
        }
        if (p.pendente()) expirar(p);
        tx.executeWithoutResult(s -> {
            processadas.registrar(c);
            pagamentos.findById(p.getId()).orElseThrow().cancelar(motivo, LocalDateTime.now(clock));
            respostas.enviar(c, respostaSemPagamento, Eventos.PAGAMENTO_ESTORNADO.equals(respostaSemPagamento)
                    ? Eventos.pagamentoEstornado(null) : Eventos.motivo(motivo));
        });
    }

    // notificação do mercado pago, com assinatura já conferida; o corpo não vale, consulta o pagamento
    public void notificacao(String tipo, String acao, String recursoId, String requestId, String corpo) {
        notificacoes.save(NotificacaoMercadoPago.builder().tipo(tipo).acao(acao).recursoId(recursoId)
                .requestId(requestId).corpo(corpo).recebidaEm(LocalDateTime.now(clock)).build());
        if (!"payment".equals(tipo) || recursoId == null) return;
        PagamentoMp pm;
        try {
            pm = mp.consultarPagamento(recursoId);
        } catch (MercadoPagoException e) {
            if (e.isTecnico()) throw e;
            log.warn("pagamento {} da notificação não encontrado no mercado pago", recursoId);
            return;
        }
        aplicar(pm);
    }

    // job de 5 em 5 minutos, para notificação perdida (ADR-013)
    public void consultarPendentes(int lote) {
        for (Pagamento p : pagamentos.findByStatusOrderByAtualizadoEm(StatusPagamento.PENDENTE, org.springframework.data.domain.Limit.of(lote))) {
            try {
                List<PagamentoMp> lista = mp.pagamentosDaOs(p.getOsId());
                lista.stream().filter(PagamentoMp::aprovado).findFirst()
                        .or(() -> lista.stream().findFirst())
                        .ifPresent(this::aplicar);
            } catch (Exception e) {
                log.warn("falha ao consultar o pagamento da OS {}: {}", p.getOsId(), e.getMessage());
            }
        }
    }

    // muda o pagamento conforme o status no mercado pago; repetido não responde de novo
    void aplicar(PagamentoMp pm) {
        if (pm.osId() == null) return;
        Pagamento p = pagamentos.findByOsId(pm.osId()).orElse(null);
        if (p == null) {
            log.warn("pagamento {} do mercado pago sem cobrança para a OS {}", pm.id(), pm.osId());
            return;
        }
        if (pm.aprovado() && (p.getStatus() == StatusPagamento.CANCELADO || p.getStatus() == StatusPagamento.RECUSADO)) {
            // pago depois do cancelamento: o cliente nunca fica cobrado por OS cancelada
            EstornoMp e = mp.estornar(pm.id(), "tardio-" + pm.id());
            tx.executeWithoutResult(s -> registrarEstorno(pagamentos.findById(p.getId()).orElseThrow(), pm.id(), e,
                    "Pagamento aprovado depois do cancelamento"));
            log.warn("pagamento {} da OS {} chegou depois do cancelamento e foi estornado", pm.id(), pm.osId());
            return;
        }
        tx.executeWithoutResult(s -> {
            Pagamento atual = pagamentos.findById(p.getId()).orElseThrow();
            LocalDateTime agora = LocalDateTime.now(clock);
            if (pm.aprovado() && atual.confirmar(pm.id(), pm.metodo(), agora)) {
                respostas.enviar(orcamento(atual), Eventos.PAGAMENTO_CONFIRMADO, Eventos.pagamentoConfirmado(atual));
            } else if (pm.recusado() && atual.recusar(pm.id(), pm.detalhe(), agora)) {
                respostas.enviar(orcamento(atual), Eventos.PAGAMENTO_RECUSADO,
                        new Eventos.PagamentoRecusado(pm.id(), pm.detalhe()));
            } else if (pm.devolvido() && atual.getStatus() == StatusPagamento.APROVADO) {
                atual.estornar("Devolvido no Mercado Pago: " + pm.status(), agora);
            }
        });
    }

    @Transactional(readOnly = true)
    public PagamentoResponse buscar(Long osId) {
        Pagamento p = pagamentos.findByOsId(osId)
                .orElseThrow(() -> new NaoEncontradoException("Pagamento da OS #" + osId + " não encontrado"));
        ClienteAutenticado.verificar(orcamento(p).getCliente().documento(), "Pagamento da OS #" + osId + " não encontrado");
        return PagamentoResponse.of(p, estornos.findByPagamentoId(p.getId()));
    }

    // corrida entre a confirmação e o cancelamento: confere no mercado pago antes de cancelar
    private String aprovadoNoMp(Pagamento p) {
        return mp.pagamentosDaOs(p.getOsId()).stream().filter(PagamentoMp::aprovado).map(PagamentoMp::id).findFirst().orElse(null);
    }

    private void expirar(Pagamento p) {
        if (p.getPreferenciaId() == null) return;
        try {
            mp.expirarPreferencia(p.getPreferenciaId(), clock.instant());
        } catch (MercadoPagoException e) {
            if (e.isTecnico()) throw e;
            log.warn("não deu para expirar a preferência {} da OS {}: {}", p.getPreferenciaId(), p.getOsId(), e.getMessage());
        }
    }

    private Estorno registrarEstorno(Pagamento p, String mpPagamentoId, EstornoMp e, String motivo) {
        LocalDateTime agora = LocalDateTime.now(clock);
        if (p.getStatus() != StatusPagamento.APROVADO) p.aprovadoDepoisDeCancelado(mpPagamentoId, null);
        p.estornar(motivo, agora);
        return estornos.save(Estorno.builder().pagamentoId(p.getId()).mpEstornoId(e.id())
                .valor(e.valor() != null ? e.valor() : p.getValor()).motivo(motivo).criadoEm(agora).build());
    }

    private Estorno ultimoEstorno(Pagamento p) {
        List<Estorno> lista = estornos.findByPagamentoId(p.getId());
        return lista.isEmpty() ? null : lista.getLast();
    }

    private Orcamento orcamento(Pagamento p) {
        return orcamentos.findById(p.getOrcamentoId()).orElseThrow();
    }

    private void naoProcessada(Comando c) {
        if (processadas.jaProcessada(c.messageId())) throw new MensagemDuplicada(c.messageId());
    }

    private void responder(Comando c, String tipo, Object payload) {
        tx.executeWithoutResult(s -> {
            processadas.registrar(c);
            respostas.enviar(c, tipo, payload);
        });
    }
}
