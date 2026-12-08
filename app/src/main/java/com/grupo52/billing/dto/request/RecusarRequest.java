package com.grupo52.billing.dto.request;

import com.grupo52.billing.validation.SafeDto;
import jakarta.validation.constraints.Size;

@SafeDto
public record RecusarRequest(@Size(max = 500) String motivo) {
}
