package com.grupo52.billing.validation;

import com.grupo52.billing.dto.request.RecusarRequest;
import jakarta.validation.ConstraintValidatorContext;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class ValidadoresTest {

    @ParameterizedTest
    @ValueSource(strings = {"<b>", "javascript:alert(1)", "x' or '1", "a; drop table x", "../etc", "${x}", "#{x}"})
    void textoPerigoso(String valor) {
        assertThat(SafeDtoValidator.seguro(valor)).isFalse();
    }

    @Test
    void recordSeguroEPerigoso() {
        SafeDtoValidator v = new SafeDtoValidator();
        ConstraintValidatorContext ctx = mock(ConstraintValidatorContext.class, RETURNS_DEEP_STUBS);
        assertThat(v.isValid(new RecusarRequest("caro demais"), ctx)).isTrue();
        assertThat(v.isValid(new RecusarRequest(null), ctx)).isTrue();
        assertThat(v.isValid(new RecusarRequest("<script>"), ctx)).isFalse();
    }
}
