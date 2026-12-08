package com.grupo52.billing.gateway;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Component
@RequiredArgsConstructor
public class ConfiguracaoGateway {

    private final JdbcTemplate jdbc;

    // grava o candidato só se ainda não existe; quem perder a corrida lê o valor do outro pod.
    // transação própria porque pode ser chamado depois do commit de outra
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public String valorOuCriar(String chave, String candidato) {
        jdbc.update("insert into configuracao (chave, valor) values (?, ?) on conflict do nothing", chave, candidato);
        return jdbc.queryForObject("select valor from configuracao where chave = ?", String.class, chave);
    }
}
