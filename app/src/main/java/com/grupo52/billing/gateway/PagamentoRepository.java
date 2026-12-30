package com.grupo52.billing.gateway;

import com.grupo52.billing.domain.Pagamento;
import com.grupo52.billing.domain.enums.StatusPagamento;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface PagamentoRepository extends JpaRepository<Pagamento, Long> {

    Optional<Pagamento> findByOsId(Long osId);

    List<Pagamento> findByStatusInOrderByAtualizadoEm(Collection<StatusPagamento> status, Limit limit);
}
