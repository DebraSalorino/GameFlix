package com.gameflix.catalog;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.authentication.JwtGrantedAuthoritiesConverter;
import org.springframework.security.web.SecurityFilterChain;

import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import java.util.Base64;

/**
 * Security settings of the Catalog Service: which paths are public, and how tokens are checked.
 *
 * <p>Where it sits: Spring Security's filters run <b>before</b> any controller. When a request
 * carries {@code Authorization: Bearer <token>}, they check the token with the {@link JwtDecoder}
 * below, using the secret shared with the Auth Service. This service never calls Auth.
 *
 * <p>Satisfies docs/SPEC.md section 4 (stateless, CSRF off, no form login or HTTP Basic, "Token
 * check": HS256 from JWT_SECRET, at least 32 bytes, refuse to start without it, validate signature,
 * exp and iss), section 6 (which endpoints are public) and section 11, rule E-7 (admin paths).
 */
// @Configuration: this class declares beans (shared objects Spring creates and injects).
@Configuration
public class SecurityConfig {

    // The value every token's "iss" (issuer) claim must have: tokens come from the Auth Service.
    private static final String TOKEN_ISSUER = "gameflix-auth";

    /**
     * Defines the security rules for every HTTP request.
     *
     * @param http Spring Security's builder for the filter chain
     * @return the finished filter chain
     * @throws Exception if Spring Security cannot build the chain
     */
    // @Bean: the object this method returns is created once and managed by Spring.
    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        http
                // SECURITY: CSRF protection is off. The token travels in the Authorization header,
                // which a browser never adds by itself, so a forged request carries no credential.
                .csrf(csrf -> csrf.disable())
                // SECURITY: never create an HTTP session; every request brings its own token.
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth
                        // SECURITY: rule E-7. Administrator paths need role ADMIN. No admin
                        // endpoints exist yet; future ones drop into an already protected path.
                        .requestMatchers("/api/v1/admin/**").hasRole("ADMIN")
                        // SECURITY: browsing the catalog is public (docs/SPEC.md section 6).
                        // "{gameId}" matches one path segment only, so .../access-rules is NOT public.
                        .requestMatchers(HttpMethod.GET, "/api/v1/games", "/api/v1/games/{gameId}", "/api/v1/genres").permitAll()
                        // SECURITY: the health check is public for Docker; only health is exposed.
                        .requestMatchers(HttpMethod.GET, "/actuator/health").permitAll()
                        // SECURITY: everything else, including /access-rules, needs a valid token.
                        .anyRequest().authenticated())
                // SECURITY: read "Authorization: Bearer <jwt>", check it with the JwtDecoder bean,
                // and turn its "role" claim into a Spring Security role with the converter below.
                .oauth2ResourceServer(oauth2 -> oauth2.jwt(jwt -> jwt.jwtAuthenticationConverter(roleConverter())))
                // SECURITY: no HTML login page and no username:password header; only JWTs.
                .formLogin(form -> form.disable())
                .httpBasic(basic -> basic.disable());

        return http.build();
    }

    /**
     * Builds the secret key that checks tokens, from {@code gameflix.jwt.secret}.
     *
     * @param base64Secret the Base64 secret from the JWT_SECRET environment variable (no default)
     * @return an HMAC-SHA256 key
     * @throws IllegalStateException at startup if the secret is blank, not Base64, or shorter than
     *         32 bytes, so the service never runs with a weak or missing key
     */
    // @Value: copies a property from application.properties into the parameter.
    @Bean
    public SecretKey jwtSecretKey(@Value("${gameflix.jwt.secret}") String base64Secret) {
        // SECURITY: refuse to start without a secret.
        if (base64Secret == null || base64Secret.isBlank()) {
            throw new IllegalStateException(
                    "gameflix.jwt.secret is missing. Set JWT_SECRET (the same value the Auth Service uses).");
        }

        // Turn the Base64 text back into raw bytes; report bad Base64 clearly.
        byte[] keyBytes;
        try {
            keyBytes = Base64.getDecoder().decode(base64Secret.trim());
        } catch (IllegalArgumentException notBase64) {
            throw new IllegalStateException("gameflix.jwt.secret is not valid Base64.");
        }

        // SECURITY: HS256 needs a key of at least 256 bits (32 bytes).
        if (keyBytes.length < 32) {
            throw new IllegalStateException(
                    "gameflix.jwt.secret must decode to at least 32 bytes but decodes to " + keyBytes.length + ".");
        }

        return new SecretKeySpec(keyBytes, "HmacSHA256");
    }

    /**
     * The token checker Spring Security uses on every request that carries a token.
     *
     * @param jwtSecretKey the shared HMAC key
     * @return a decoder that rejects a bad signature, an expired token or a wrong issuer (→ 401)
     */
    @Bean
    public JwtDecoder jwtDecoder(SecretKey jwtSecretKey) {
        // SECURITY: accept only HS256 signatures made with the shared key.
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withSecretKey(jwtSecretKey)
                .macAlgorithm(MacAlgorithm.HS256)
                .build();
        // SECURITY: also check exp, nbf and iss = gameflix-auth.
        decoder.setJwtValidator(JwtValidators.createDefaultWithIssuer(TOKEN_ISSUER));
        return decoder;
    }

    /**
     * Turns the token's {@code role} claim ("USER" or "ADMIN") into the Spring Security role
     * {@code ROLE_USER} or {@code ROLE_ADMIN}, which {@code hasRole("ADMIN")} checks.
     *
     * @return the converter used by the resource server above
     */
    private JwtAuthenticationConverter roleConverter() {
        JwtGrantedAuthoritiesConverter authoritiesConverter = new JwtGrantedAuthoritiesConverter();
        // Read the "role" claim instead of the default "scope" claim.
        authoritiesConverter.setAuthoritiesClaimName("role");
        // hasRole("ADMIN") looks for "ROLE_ADMIN", so add that prefix.
        authoritiesConverter.setAuthorityPrefix("ROLE_");

        JwtAuthenticationConverter converter = new JwtAuthenticationConverter();
        converter.setJwtGrantedAuthoritiesConverter(authoritiesConverter);
        return converter;
    }
}
