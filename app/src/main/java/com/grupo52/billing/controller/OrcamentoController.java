package com.grupo52.billing.controller;

import com.grupo52.billing.dto.request.AprovarRequest;
import com.grupo52.billing.dto.request.RecusarRequest;
import com.grupo52.billing.dto.response.OrcamentoResponse;
import com.grupo52.billing.usecase.OrcamentoUseCase;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

@RestController
@RequiredArgsConstructor
public class OrcamentoController {

    private final OrcamentoUseCase useCase;

    @GetMapping("/orcamentos/{osId}")
    public OrcamentoResponse buscar(@PathVariable Long osId) {
        return useCase.buscar(osId, true);
    }

    // mesmo caminho da fase 3; sem corpo aprova tudo
    @PostMapping("/ordensDeServico/{osId}/aprovar")
    public OrcamentoResponse aprovar(@PathVariable Long osId, @Valid @RequestBody(required = false) AprovarRequest request) {
        return useCase.aprovar(osId, request == null ? null : request.servicosAprovados(), true);
    }

    @PostMapping("/ordensDeServico/{osId}/recusar")
    public OrcamentoResponse recusar(@PathVariable Long osId, @Valid @RequestBody(required = false) RecusarRequest request) {
        return useCase.recusar(osId, request == null ? null : request.motivo(), true);
    }
}
