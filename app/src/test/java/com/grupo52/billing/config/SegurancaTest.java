package com.grupo52.billing.config;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {"app.security.enabled=true", "app.security.jwt.jwk-set-uri=http://localhost/jwks"})
@AutoConfigureMockMvc
class SegurancaTest {

    private static final SimpleGrantedAuthority CLIENTE = new SimpleGrantedAuthority("ROLE_CLIENTE");

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private JwtDecoder jwtDecoder;

    @Test
    void clienteVeOrcamentoEPagamentoEDecide() throws Exception {
        mvc.perform(get("/orcamentos/1")).andExpect(status().isUnauthorized());
        // passa pela autorização e cai no 404 da própria rota
        mvc.perform(get("/orcamentos/1").with(jwt().authorities(CLIENTE))).andExpect(status().isNotFound());
        mvc.perform(get("/pagamentos/1").with(jwt().authorities(CLIENTE))).andExpect(status().isNotFound());
        mvc.perform(post("/ordensDeServico/1/aprovar").with(jwt().authorities(CLIENTE))).andExpect(status().isNotFound());
        mvc.perform(post("/ordensDeServico/1/recusar").with(jwt().authorities(CLIENTE))).andExpect(status().isNotFound());
    }

    @Test
    void restoEhSoDaEquipe() throws Exception {
        mvc.perform(get("/orcamentos").with(jwt().authorities(CLIENTE))).andExpect(status().isForbidden());
        mvc.perform(get("/orcamentos").with(jwt().authorities(new SimpleGrantedAuthority("ROLE_ADMIN"))))
                .andExpect(status().isNotFound());
    }

    @Test
    void infoHealthLinkEWebhookSaoPublicos() throws Exception {
        mvc.perform(get("/billing/info")).andExpect(status().isOk());
        mvc.perform(get("/actuator/health")).andExpect(status().isOk());
        // sem token hmac ou assinatura válidos a própria rota recusa
        mvc.perform(get("/aprovacao/1").param("token", "x")).andExpect(status().isForbidden());
        mvc.perform(post("/webhooks/mercadopago")).andExpect(status().isUnauthorized());
    }
}
