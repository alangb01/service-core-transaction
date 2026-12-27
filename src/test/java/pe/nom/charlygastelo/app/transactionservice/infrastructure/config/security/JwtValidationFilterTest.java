package pe.nom.charlygastelo.app.transactionservice.infrastructure.config.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.jsonwebtoken.JwtParser;
import io.jsonwebtoken.Jwts;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.security.core.context.ReactiveSecurityContextHolder;
import reactor.core.publisher.Mono;

class JwtValidationFilterTest {

    @Test
    void validRs256TokenAuthenticatesPrincipal() throws Exception {
        KeyPair keyPair = generateKeyPair();
        JwtValidationFilter filter = newFilter(keyPair);
        String token = createToken(keyPair, false);
        MockServerWebExchange exchange = exchangeWithToken(token);

        filter.filter(exchange, ignored -> ReactiveSecurityContextHolder.getContext()
                .doOnNext(context -> {
                    UserPrincipal principal = (UserPrincipal) context.getAuthentication().getPrincipal();
                    assertEquals("user-123", principal.userId());
                    assertEquals("customer-456", principal.customerId());
                    assertEquals(List.of("CUSTOMER"), principal.roles());
                    assertTrue(context.getAuthentication().getAuthorities()
                            .stream().anyMatch(authority -> authority.getAuthority().equals("ROLE_CUSTOMER")));
                })
                .then()).block();

        assertNull(exchange.getResponse().getStatusCode());
    }

    @Test
    void rejectsInvalidSignatureAndNonRs256Tokens() throws Exception {
        KeyPair verificationKey = generateKeyPair();
        JwtValidationFilter filter = newFilter(verificationKey);
        assertUnauthorized(filter, createToken(generateKeyPair(), false));
        assertUnauthorized(filter, createToken(verificationKey, true));
    }

    @Test
    void loadsConfiguredPublicKeyFromPemResource() throws Exception {
        assertNotNull(new JwtConfig().jwtParser(new ClassPathResource("publicKey.pem")));
    }

    private void assertUnauthorized(JwtValidationFilter filter, String token) {
        MockServerWebExchange exchange = exchangeWithToken(token);
        AtomicBoolean chainInvoked = new AtomicBoolean();
        filter.filter(exchange, ignored -> {
            chainInvoked.set(true);
            return Mono.empty();
        }).block();
        assertEquals(HttpStatus.UNAUTHORIZED, exchange.getResponse().getStatusCode());
        assertFalse(chainInvoked.get());
    }

    private JwtValidationFilter newFilter(KeyPair keyPair) {
        SecurityPermitPathsProperties permitPaths = new SecurityPermitPathsProperties();
        permitPaths.setPermitPaths(List.of());
        JwtParser parser = Jwts.parser().verifyWith(keyPair.getPublic()).build();
        return new JwtValidationFilter(permitPaths, parser);
    }

    private MockServerWebExchange exchangeWithToken(String token) {
        return MockServerWebExchange.from(
                MockServerHttpRequest.get("/api/transactions")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
        );
    }

    private KeyPair generateKeyPair() throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        return generator.generateKeyPair();
    }

    private String createToken(KeyPair keyPair, boolean useRs512) {
        var builder = Jwts.builder()
                .subject("user-123")
                .claim("customerId", "customer-456")
                .claim("roles", List.of("CUSTOMER"))
                .expiration(Date.from(Instant.now().plusSeconds(60)));
        return useRs512
                ? builder.signWith(keyPair.getPrivate(), Jwts.SIG.RS512).compact()
                : builder.signWith(keyPair.getPrivate(), Jwts.SIG.RS256).compact();
    }
}
