package com.grupo52.billing.usecase;

import com.grupo52.billing.config.ClienteAutenticado;
import com.grupo52.billing.domain.Orcamento;
import com.grupo52.billing.domain.OrcamentoItem;
import com.grupo52.billing.domain.OrcamentoServico;
import com.grupo52.billing.domain.enums.StatusOrcamento;
import com.grupo52.billing.dto.evento.Eventos;
import com.grupo52.billing.dto.evento.GerarOrcamento;
import com.grupo52.billing.dto.response.OrcamentoResponse;
import com.grupo52.billing.exception.NaoEncontradoException;
import com.grupo52.billing.gateway.OrcamentoRepository;
import com.grupo52.billing.messaging.Comando;
import com.grupo52.billing.messaging.Processadas;
import com.grupo52.billing.messaging.Respostas;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.hibernate.Hibernate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Objects;

@Slf4j
@Service
@RequiredArgsConstructor
public class OrcamentoUseCase {

    private final OrcamentoRepository repository;
    private final Processadas processadas;
    private final Respostas respostas;
    private final Notificador notificador;
    private final Clock clock;

    // passo 3 da saga
    @Transactional
    public void gerar(Comando c, GerarOrcamento cmd) {
        processadas.registrar(c);
        Orcamento existente = repository.findByOsId(c.osId()).orElse(null);
        if (existente != null) {
            log.info("orçamento da OS {} já existe, só repete a resposta", c.osId());
            respostas.enviar(c, Eventos.ORCAMENTO_GERADO, Eventos.orcamentoGerado(existente));
            return;
        }
        if (cmd.cliente() == null || cmd.servicos() == null || cmd.servicos().isEmpty()) {
            throw new IllegalArgumentException("GerarOrcamento da OS " + c.osId() + " sem cliente ou sem serviços");
        }
        List<OrcamentoServico> servicos = cmd.servicos().stream().map(OrcamentoUseCase::servico).toList();
        Orcamento o = Orcamento.builder()
                .osId(c.osId())
                .sagaId(c.sagaId())
                .correlationId(c.correlationId())
                .status(StatusOrcamento.AGUARDANDO_APROVACAO)
                .cliente(cmd.cliente())
                .veiculo(cmd.veiculo())
                .precoHora(cmd.precoHora())
                .total(servicos.stream().map(OrcamentoServico::getTotal).reduce(BigDecimal.ZERO, BigDecimal::add))
                .criadoEm(LocalDateTime.now(clock))
                .build();
        o.getServicos().addAll(servicos);
        repository.save(o);
        respostas.enviar(o, Eventos.ORCAMENTO_GERADO, Eventos.orcamentoGerado(o));
        DepoisDoCommit.executar(() -> notificador.orcamento(o));
    }

    // passo 4: cliente (token por cpf), equipe ou link do e-mail
    @Transactional
    public OrcamentoResponse aprovar(Long osId, List<Long> servicoIds, boolean conferirDono) {
        Orcamento o = carregar(osId, conferirDono);
        o.aprovar(servicoIds, LocalDateTime.now(clock));
        respostas.enviar(o, Eventos.ORCAMENTO_APROVADO, Eventos.orcamentoAprovado(o));
        return OrcamentoResponse.of(o);
    }

    @Transactional
    public OrcamentoResponse recusar(Long osId, String motivo, boolean conferirDono) {
        Orcamento o = carregar(osId, conferirDono);
        o.recusar(motivo, LocalDateTime.now(clock));
        respostas.enviar(o, Eventos.ORCAMENTO_RECUSADO, Eventos.motivo(motivo));
        return OrcamentoResponse.of(o);
    }

    // compensação: responde sucesso mesmo sem orçamento
    @Transactional
    public void cancelar(Comando c, String motivo) {
        processadas.registrar(c);
        repository.findByOsId(c.osId()).ifPresent(o -> o.cancelar(motivo, LocalDateTime.now(clock)));
        respostas.enviar(c, Eventos.ORCAMENTO_CANCELADO, Eventos.motivo(motivo));
    }

    @Transactional(readOnly = true)
    public OrcamentoResponse buscar(Long osId, boolean conferirDono) {
        return OrcamentoResponse.of(carregar(osId, conferirDono));
    }

    // a página do link é aberta sem login; o token já garante a OS
    private Orcamento carregar(Long osId, boolean conferirDono) {
        Orcamento o = repository.findByOsId(osId)
                .orElseThrow(() -> new NaoEncontradoException("Orçamento da OS #" + osId + " não encontrado"));
        if (conferirDono) ClienteAutenticado.verificar(o.getCliente().documento(), "Orçamento da OS #" + osId + " não encontrado");
        return o;
    }

    // para usar fora da transação (e-mail, pdf)
    static Orcamento inicializado(Orcamento o) {
        o.getServicos().forEach(s -> Hibernate.initialize(s.getItens()));
        return o;
    }

    // total vem do Execution; sem ele, mão de obra mais itens
    private static OrcamentoServico servico(GerarOrcamento.Servico s) {
        List<OrcamentoItem> itens = s.itens() == null ? List.of() : s.itens().stream()
                .map(i -> OrcamentoItem.builder().sku(i.sku()).nome(i.nome()).tipo(i.tipo())
                        .quantidade(i.quantidade()).precoUnitario(i.precoUnitario()).build())
                .toList();
        BigDecimal total = s.total() != null ? s.total() : itens.stream().map(OrcamentoItem::total)
                .reduce(Objects.requireNonNullElse(s.precoHoras(), BigDecimal.ZERO), BigDecimal::add);
        OrcamentoServico servico = OrcamentoServico.builder()
                .servicoId(Objects.requireNonNull(s.servicoId(), "servicoId"))
                .nome(s.nome())
                .horasTecnicas(s.horasTecnicas())
                .precoHoras(s.precoHoras())
                .total(total)
                .build();
        servico.getItens().addAll(itens);
        return servico;
    }
}
