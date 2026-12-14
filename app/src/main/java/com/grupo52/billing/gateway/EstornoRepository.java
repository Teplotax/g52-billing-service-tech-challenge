package com.grupo52.billing.gateway;

import com.grupo52.billing.domain.Estorno;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface EstornoRepository extends JpaRepository<Estorno, Long> {

    List<Estorno> findByPagamentoId(Long pagamentoId);
}
