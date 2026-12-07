package com.gameflix.subscription;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.core.convert.converter.Converter;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.InvalidBearerTokenException;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.preauth.PreAuthenticatedAuthenticationToken;

import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import java.util.Base64;
import java.util.List;

/**
 * Security settings of the Subscription Service: which paths are public, how tokens are checked,
 * and how a verified token becomes a {@link CurrentUser}.
 *
 * <p>Where it sits: Spring Security's filters run <b>before</b> any controller. When a request
 * carries {@code Authorization: Bearer <token>}, they check the token with the {@link JwtDecoder}
 * below, using the secret shared with the Auth Service. This service never calls Auth.
 *
 * <p>Satisfies docs/SPEC.md section 4 (stateless, CSRF off, no form login or HTTP Basic, "Token
 * check": HS256 from JWT_SECRET, at least 32 bytes, refuse to start without it, validate signature,
 * exp and iss), section 7 (which endpoints are public) and section 11, rules E-1 (claims read once,
 * into {@link CurrentUser}) and E-7 (admin paths).
 */
// @Configuration: this class declares beans (shared objects Spring creates and injects).
@Configuration
public class SecurityConfig {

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
                        // SECURITY: service-only endpoints (docs/SPEC-R2.md section 3.5, D-71): only a
                        // token with role SERVICE, which Auth signs for calls with no user, gets in.
                        // USER and ADMIN tokens get 403.
                        .requestMatchers("/api/v1/internal/**").hasRole("SERVICE")
                        .requestMatchers("/api/v1/admin/**").hasRole("ADMIN")
                        // SECURITY: the plan list is public (docs/SPEC.md section 7); a token, if
                        // sent, only changes the currency.
                        .requestMatchers(HttpMethod.GET, "/api/v1/plans").permitAll()
                        // SECURITY: the health check is public for Docker; only health is exposed.
                        .requestMatchers(HttpMethod.GET, "/actuator/health").permitAll()
                        // SECURITY: everything else (checkout, payment, sessions) needs a valid token.
                        // SECURITY: every other path needs a USER or ADMIN token. A SERVICE token
                        // (calls with no user, D-71) is accepted only on the internal paths above,
                        // so it can never act as a user (run 04 review).
                        .anyRequest().hasAnyRole("USER", "ADMIN"))
                // SECURITY: read "Authorization: Bearer <jwt>", check it with the JwtDecoder bean,
                // then turn the verified token into a CurrentUser with the converter below.
                .oauth2ResourceServer(oauth2 -> oauth2.jwt(jwt -> jwt.jwtAuthenticationConverter(currentUserConverter())))
                // SECURITY: no HTML login page and no username:password header; only JWTs.
                .formLogin(form -> form.disable())
                .httpBasic(basic -> basic.disable());

        return http.build();
    }

    /**
     * Builds the current secret key that checks tokens, from {@code gameflix.jwt.secret}.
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
        return toHmacKey(base64Secret, "gameflix.jwt.secret");
    }

    /**
     * The token checker Spring Security uses on every request that carries a token. It picks the
     * current key or, during a rotation, the previous key by the token's {@code kid}
     * (docs/SPEC-R2.md section 3.3, docs/RUNBOOK.md).
     *
     * @param jwtSecretKey   the current key (JWT_SECRET)
     * @param keyId          the current key's id (JWT_KEY_ID, default k1)
     * @param previousSecret the previous secret (JWT_PREVIOUS_SECRET), blank when none
     * @param previousKeyId  the previous key's id (JWT_PREVIOUS_KEY_ID), blank when none
     * @return a decoder that rejects an unknown key id, a bad signature, an expired token or a
     *         wrong issuer (→ 401)
     * @throws IllegalStateException at startup if a previous secret is given without an id, or is
     *         not a valid 32-byte Base64 key
     */
    @Bean
    public JwtDecoder jwtDecoder(SecretKey jwtSecretKey,
                                 @Value("${gameflix.jwt.key-id}") String keyId,
                                 @Value("${gameflix.jwt.previous-secret}") String previousSecret,
                                 @Value("${gameflix.jwt.previous-key-id}") String previousKeyId) {
        // No previous key unless a previous secret is configured.
        SecretKey previousKey = null;
        if (previousSecret != null && !previousSecret.isBlank()) {
            // SECURITY: a previous key without an id could never be selected; stop instead.
            if (previousKeyId == null || previousKeyId.isBlank()) {
                throw new IllegalStateException(
                        "JWT_PREVIOUS_SECRET is set but JWT_PREVIOUS_KEY_ID is not. Set both or neither.");
            }
            // SECURITY: the same id twice would send every old token to the new key, signing
            // everybody out without a warning; stop instead (run 04 review).
            if (previousKeyId.equals(keyId)) {
                throw new IllegalStateException(
                        "JWT_PREVIOUS_KEY_ID must differ from JWT_KEY_ID. Give the new key a new id.");
            }
            previousKey = toHmacKey(previousSecret, "gameflix.jwt.previous-secret");
        }
        return new KeyIdJwtDecoder(jwtSecretKey, keyId, previousKey, previousKeyId);
    }

    /**
     * Turns a Base64 secret into an HMAC-SHA256 key, refusing anything too weak.
     *
     * @param base64Secret the secret as Base64 text
     * @param propertyName the property it came from, for the error message
     * @return the key
     * @throws IllegalStateException if the text is not Base64 or decodes to fewer than 32 bytes
     */
    private static SecretKey toHmacKey(String base64Secret, String propertyName) {
        // Turn the Base64 text back into raw bytes; report bad Base64 clearly.
        byte[] keyBytes;
        try {
            keyBytes = Base64.getDecoder().decode(base64Secret.trim());
        } catch (IllegalArgumentException notBase64) {
            throw new IllegalStateException(propertyName + " is not valid Base64.");
        }

        // SECURITY: HS256 needs a key of at least 256 bits (32 bytes).
        if (keyBytes.length < 32) {
            throw new IllegalStateException(
                    propertyName + " must decode to at least 32 bytes but decodes to " + keyBytes.length + ".");
        }

        return new SecretKeySpec(keyBytes, "HmacSHA256");
    }

    /**
     * Turns a verified token into the request's authentication: the principal is a
     * {@link CurrentUser} (rule E-1: the only place claims are read), and the token's role becomes
     * the Spring Security role {@code ROLE_USER} or {@code ROLE_ADMIN}, which {@code hasRole} checks.
     * Controllers then receive the caller with {@code @AuthenticationPrincipal CurrentUser}.
     *
     * @return the converter used by the resource server above
     */
    private Converter<Jwt, AbstractAuthenticationToken> currentUserConverter() {
        // The lambda below runs once per request, after the signature, issuer and expiry passed.
        return jwt -> {
            // SECURITY: a signed token with an unreadable sub or profileId, or no role, is refused
            // with 401 (an AuthenticationException) instead of failing with 500 (run 04 review).
            CurrentUser user;
            try {
                user = CurrentUser.from(jwt);
            } catch (NumberFormatException badNumber) {
                throw new InvalidBearerTokenException("The token's claims cannot be read");
            }
            if (user.role() == null) {
                throw new InvalidBearerTokenException("The token has no role");
            }
            List<GrantedAuthority> authorities = List.of(new SimpleGrantedAuthority("ROLE_" + user.role()));
            // "Pre-authenticated": the Auth Service already checked the password; this service only
            // trusts its signed token. The token itself is kept as the credentials.
            return new PreAuthenticatedAuthenticationToken(user, jwt, authorities);
        };
    }
}
