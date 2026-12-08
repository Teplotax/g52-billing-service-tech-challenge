package com.grupo52.billing.config;

import com.grupo52.billing.exception.NaoEncontradoException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

import java.util.Objects;
import java.util.Optional;

// token de cliente (cpf) só enxerga o próprio orçamento e pagamento; admin e auth desligada passam direto
public final class ClienteAutenticado {

    private ClienteAutenticado() {}

    public static Optional<String> cpf() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth instanceof JwtAuthenticationToken jwt
                && auth.getAuthorities().stream().anyMatch(a -> "ROLE_CLIENTE".equals(a.getAuthority()))) {
            // sem a claim não pode cair no caminho do admin
            return Optional.of(Objects.requireNonNullElse(jwt.getToken().getClaimAsString("cpf"), ""));
        }
        return Optional.empty();
    }

    // 404 em vez de 403 pra não revelar que o registro existe
    public static void verificar(String documento, String mensagem) {
        Optional<String> cpf = cpf();
        if (cpf.isPresent() && !cpf.get().equals(documento)) {
            throw new NaoEncontradoException(mensagem);
        }
    }
}
