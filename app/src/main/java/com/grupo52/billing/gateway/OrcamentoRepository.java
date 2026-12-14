package com.grupo52.billing.gateway;

import com.grupo52.billing.domain.Orcamento;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface OrcamentoRepository extends JpaRepository<Orcamento, Long> {

    Optional<Orcamento> findByOsId(Long osId);
}
