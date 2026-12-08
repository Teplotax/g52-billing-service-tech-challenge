package com.grupo52.billing.gateway;

import com.grupo52.billing.domain.NotificacaoMercadoPago;
import org.springframework.data.jpa.repository.JpaRepository;

public interface NotificacaoRepository extends JpaRepository<NotificacaoMercadoPago, Long> {
}
