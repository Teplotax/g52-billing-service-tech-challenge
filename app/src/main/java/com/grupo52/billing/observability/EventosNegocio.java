package com.grupo52.billing.observability;

import com.newrelic.api.agent.NewRelic;
import org.slf4j.MDC;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.Map;

// eventos customizados dos dashboards e alertas do new relic
public final class EventosNegocio {

    public static final String PAGAMENTO_ATUALIZADO = "PagamentoAtualizado";
    public static final String INTEGRACAO_FALHA = "IntegracaoFalha";
    public static final String MENSAGEM_FALHOU = "MensagemFalhou";

    private EventosNegocio() {}

    // detalhe: meio de pagamento, ou o motivo da recusa e do estorno
    public static Map<String, Object> pagamento(Long osId, String situacao, BigDecimal valor, String detalhe) {
        Map<String, Object> atributos = new HashMap<>();
        atributos.put("osId", osId);
        atributos.put("situacao", situacao);
        if (valor != null) atributos.put("valor", valor.doubleValue());
        if (detalhe != null) atributos.put("detalhe", detalhe);
        return enviar(PAGAMENTO_ATUALIZADO, atributos);
    }

    // só a classe do erro: a mensagem do smtp traz o e-mail do cliente
    public static Map<String, Object> integracaoFalha(String integracao, String operacao, Exception e) {
        Map<String, Object> atributos = new HashMap<>();
        atributos.put("integracao", integracao);
        atributos.put("operacao", operacao);
        atributos.put("erro", e.getClass().getSimpleName());
        if (MDC.get("osId") != null) atributos.put("osId", Long.valueOf(MDC.get("osId")));
        return enviar(INTEGRACAO_FALHA, atributos);
    }

    // na última tentativa (maxReceiveCount da fila) a mensagem vai para a dlq
    public static Map<String, Object> mensagemFalhou(String tipo, String sagaId, int tentativa, Exception e) {
        Map<String, Object> atributos = new HashMap<>();
        atributos.put("tipo", tipo);
        atributos.put("tentativa", tentativa);
        atributos.put("erro", e.getClass().getSimpleName());
        if (sagaId != null) atributos.put("sagaId", sagaId);
        return enviar(MENSAGEM_FALHOU, atributos);
    }

    private static Map<String, Object> enviar(String tipo, Map<String, Object> atributos) {
        NewRelic.getAgent().getInsights().recordCustomEvent(tipo, atributos);
        return atributos;
    }
}
