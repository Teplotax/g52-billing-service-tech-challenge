package com.grupo52.billing.controller;

import com.grupo52.billing.dto.response.PagamentoResponse;
import com.grupo52.billing.usecase.CobrancaUseCase;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
public class PagamentoController {

    private final CobrancaUseCase useCase;

    @GetMapping("/pagamentos/{osId}")
    public PagamentoResponse buscar(@PathVariable Long osId) {
        return useCase.buscar(osId);
    }
}
