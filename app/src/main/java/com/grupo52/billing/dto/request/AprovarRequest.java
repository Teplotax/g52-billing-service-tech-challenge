package com.grupo52.billing.dto.request;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

import java.util.List;

// ids do catálogo; vazio ou ausente aprova todos os serviços
public record AprovarRequest(List<@NotNull @Positive Long> servicosAprovados) {
}
