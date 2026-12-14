package com.grupo52.billing.gateway;

import com.grupo52.billing.domain.NotaFiscal;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface NotaFiscalRepository extends JpaRepository<NotaFiscal, Long> {

    Optional<NotaFiscal> findByOsId(Long osId);
}
