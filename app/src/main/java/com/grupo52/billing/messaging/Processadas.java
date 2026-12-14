package com.grupo52.billing.messaging;

import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.LocalDateTime;

// deduplicação do consumo: o insert vai na transação do efeito, então uma repetida desfaz tudo
@Component
@RequiredArgsConstructor
public class Processadas {

    private final JdbcTemplate jdbc;
    private final Clock clock;

    public boolean jaProcessada(String messageId) {
        Integer n = jdbc.queryForObject("select count(*) from mensagem_processada where message_id = ?", Integer.class, messageId);
        return n != null && n > 0;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void registrar(Comando c) {
        try {
            jdbc.update("insert into mensagem_processada (message_id, tipo, processada_em) values (?, ?, ?)",
                    c.messageId(), c.type(), Timestamp.valueOf(LocalDateTime.now(clock)));
        } catch (DuplicateKeyException e) {
            throw new MensagemDuplicada(c.messageId());
        }
    }

    public int apagarAntesDe(LocalDateTime limite) {
        return jdbc.update("delete from mensagem_processada where processada_em < ?", Timestamp.valueOf(limite));
    }
}
