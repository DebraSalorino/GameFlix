package com.gameflix.web;

import com.gameflix.web.dto.AdminAccount;
import com.gameflix.web.dto.AuditPage;
import com.gameflix.web.dto.DeletionResult;
import com.gameflix.web.dto.ExportLink;
import com.gameflix.web.dto.ProfileInfo;
import com.gameflix.web.dto.SelectedProfileToken;
import com.gameflix.web.dto.TokenResult;
import com.gameflix.web.dto.UserProfile;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Calls the Auth Service: register, login, and "who am I".
 *
 * <p>Where it sits: page controller → <b>AuthClient</b> → Auth Service (HTTP). A 4xx or 5xx answer
 * becomes an exception from Spring's {@code RestClient}: the page controller handles the ones it
 * expects (400, 409, the login 401) and {@link ServiceErrorHandler} handles the rest.
 *
 * <p>Satisfies docs/SPEC.md section 8 ("RestClient, base URLs from AUTH_BASE_URL ... One client
 * class per service"; M-01).
 */
// @Component: Spring creates one shared instance and injects it into the page controllers.
@Component
public class AuthClient {

    private final RestClient restClient;

    /**
     * @param authBaseUrl for example http://localhost:8080, or http://auth-service:8080 in Compose
     * @param correlationHeaders adds the correlation and forwarded-for headers to every call
     */
    // @Value: copies a property from application.properties into the parameter.
    public AuthClient(@Value("${gameflix.auth.base-url}") String authBaseUrl,
            CorrelationHeadersInterceptor correlationHeaders) {
        // Short timeouts: a stuck service shows the error page instead of a hanging browser.
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(Duration.ofSeconds(2));
        requestFactory.setReadTimeout(Duration.ofSeconds(5));
        this.restClient = RestClient.builder()
                .baseUrl(authBaseUrl)
                .requestFactory(requestFactory)
                // Every call carries X-Correlation-Id and X-Forwarded-For (docs/SPEC-R2.md section 3.2).
                .requestInterceptor(correlationHeaders)
                .build();
    }

    /**
     * Creates an account. {@code POST /api/auth/register}.
     *
     * @param username the username typed in the form
     * @param email    the email typed in the form
     * @param password the password typed in the form (sent once, never stored or logged here)
     * @param region   US, EU or UK
     * @param marketingConsent true only if the "Send me GameFlix news and offers" box was ticked
     * @throws org.springframework.web.client.HttpClientErrorException 400 (field errors) or 409
     */
    public void register(String username, String email, String password, String region, boolean marketingConsent) {
        // A Map becomes the JSON object {"username":...,"email":...,"password":...,"region":...,
        // "marketingConsent":...} (docs/SPEC-R2.md section 4.5).
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("username", username);
        body.put("email", email);
        body.put("password", password);
        body.put("region", region);
        body.put("marketingConsent", marketingConsent);
        // toBodilessEntity(): send the request and ignore the response body (only success matters).
        restClient.post().uri("/api/auth/register")
                .contentType(MediaType.APPLICATION_JSON)
                .body(body)
                .retrieve()
                .toBodilessEntity();
    }

    /**
     * Logs in. {@code POST /api/auth/login}.
     *
     * @param email    the email typed in the form
     * @param password the password typed in the form
     * @return the access token and the refresh token (docs/SPEC-R2.md section 4.3)
     * @throws org.springframework.web.client.HttpClientErrorException 401 for a wrong email or password
     */
    public TokenResult login(String email, String password) {
        Map<String, String> body = new LinkedHashMap<>();
        body.put("email", email);
        body.put("password", password);
        return restClient.post().uri("/api/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .body(body)
                .retrieve()
                .body(TokenResult.class);
    }

    /**
     * Exchanges the refresh token for new tokens. {@code POST /api/v1/auth/refresh}.
     *
     * @param refreshToken the refresh token from the cookie
     * @return a new access token and a new refresh token
     * @throws org.springframework.web.client.HttpClientErrorException 401 when it cannot be used
     */
    public TokenResult refresh(String refreshToken) {
        Map<String, String> body = new LinkedHashMap<>();
        body.put("refreshToken", refreshToken);
        return restClient.post().uri("/api/v1/auth/refresh")
                .contentType(MediaType.APPLICATION_JSON)
                .body(body)
                .retrieve()
                .body(TokenResult.class);
    }

    /**
     * Signs out on the Auth Service by revoking the refresh token's family.
     * {@code POST /api/v1/auth/logout} (always 204).
     *
     * @param refreshToken the refresh token from the cookie
     */
    public void logout(String refreshToken) {
        Map<String, String> body = new LinkedHashMap<>();
        body.put("refreshToken", refreshToken);
        restClient.post().uri("/api/v1/auth/logout")
                .contentType(MediaType.APPLICATION_JSON)
                .body(body)
                .retrieve()
                .toBodilessEntity();
    }

    /**
     * Changes the signed-in user's password. {@code PUT /api/v1/users/me/password} (204).
     * Afterwards every refresh token of the user is revoked (docs/SPEC-R2.md section 4.3).
     *
     * @param token           the access token
     * @param currentPassword the password now in use
     * @param newPassword     the new password
     * @throws org.springframework.web.client.HttpClientErrorException 400 with "Current password is
     *         incorrect" or with field errors
     */
    public void changePassword(String token, String currentPassword, String newPassword) {
        Map<String, String> body = new LinkedHashMap<>();
        body.put("currentPassword", currentPassword);
        body.put("newPassword", newPassword);
        restClient.put().uri("/api/v1/users/me/password")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .body(body)
                .retrieve()
                .toBodilessEntity();
    }

    /**
     * Gives or withdraws marketing consent. {@code PUT /api/v1/users/me/marketing-consent}
     * (docs/SPEC-R2.md section 4.5).
     *
     * @param token   the access token
     * @param granted true to agree, false to withdraw
     */
    public void setMarketingConsent(String token, boolean granted) {
        Map<String, Boolean> body = new LinkedHashMap<>();
        body.put("granted", granted);
        restClient.put().uri("/api/v1/users/me/marketing-consent")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .body(body)
                .retrieve()
                .toBodilessEntity();
    }

    /**
     * The signed-in user's account. {@code GET /api/users/me}.
     *
     * @param token the access token from the cookie
     * @return username, email, role and region
     */
    public UserProfile me(String token) {
        return restClient.get().uri("/api/users/me")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .retrieve()
                .body(UserProfile.class);
    }

    /**
     * Accounts whose username or email contains the text. {@code GET /api/v1/admin/accounts?query=}
     * (ADMIN only; docs/SPEC-R2.md section 4.7).
     *
     * @param token the administrator's access token
     * @param query at least 2 characters
     * @return up to 20 accounts
     * @throws org.springframework.web.client.HttpClientErrorException 400 when the query is too short
     */
    public List<AdminAccount> adminSearchAccounts(String token, String query) {
        return restClient.get().uri("/api/v1/admin/accounts?query={query}", query)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .retrieve()
                .body(new ParameterizedTypeReference<List<AdminAccount>>() { });
    }

    /**
     * One account. {@code GET /api/v1/admin/accounts/{userId}}.
     *
     * @param token  the administrator's access token
     * @param userId the account
     * @return the account
     * @throws org.springframework.web.client.HttpClientErrorException 404 when there is none
     */
    public AdminAccount adminGetAccount(String token, Long userId) {
        return restClient.get().uri("/api/v1/admin/accounts/{userId}", userId)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .retrieve()
                .body(AdminAccount.class);
    }

    /**
     * Changes an account's region. {@code PUT /api/v1/admin/accounts/{userId}/region}.
     *
     * @param token  the administrator's access token
     * @param userId the account
     * @param region US, EU or UK
     * @throws org.springframework.web.client.HttpClientErrorException 400 for another value
     */
    public void adminChangeRegion(String token, Long userId, String region) {
        Map<String, String> body = new LinkedHashMap<>();
        body.put("region", region);
        restClient.put().uri("/api/v1/admin/accounts/{userId}/region", userId)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .body(body)
                .retrieve()
                .toBodilessEntity();
    }

    /**
     * Unlocks an account. {@code POST /api/v1/admin/accounts/{userId}/unlock}.
     *
     * @param token  the administrator's access token
     * @param userId the account
     */
    public void adminUnlock(String token, Long userId) {
        restClient.post().uri("/api/v1/admin/accounts/{userId}/unlock", userId)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .retrieve()
                .toBodilessEntity();
    }

    /**
     * Asks Auth to collect the user's data into a one-time download.
     * {@code POST /api/v1/users/me/exports} (docs/SPEC-R2.md section 4.6).
     *
     * @param token the access token
     * @return the link's token and expiry
     * @throws org.springframework.web.client.HttpServerErrorException 503 when a service cannot be reached
     */
    public ExportLink requestExport(String token) {
        return restClient.post().uri("/api/v1/users/me/exports")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .retrieve()
                .body(ExportLink.class);
    }

    /**
     * Downloads an export once. {@code GET /api/v1/exports/{downloadToken}}; no sign-in needed.
     *
     * @param downloadToken the secret part of the link
     * @return the JSON document's bytes
     * @throws org.springframework.web.client.HttpClientErrorException.Gone when the link was used or expired
     */
    public byte[] downloadExport(String downloadToken) {
        return restClient.get().uri("/api/v1/exports/{downloadToken}", downloadToken)
                .retrieve()
                .body(byte[].class);
    }

    /**
     * Asks Auth to delete the signed-in account. {@code POST /api/v1/users/me/deletion}
     * (docs/SPEC-R2.md section 4.6).
     *
     * @param token           the access token
     * @param password        the password as typed
     * @param confirmUsername the username as typed
     * @return the recovery code and how long it works
     * @throws org.springframework.web.client.HttpClientErrorException 400 (password, username) or
     *         409 (a subscription to cancel first)
     */
    public DeletionResult requestDeletion(String token, String password, String confirmUsername) {
        Map<String, String> body = new LinkedHashMap<>();
        body.put("password", password);
        body.put("confirmUsername", confirmUsername);
        return restClient.post().uri("/api/v1/users/me/deletion")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .body(body)
                .retrieve()
                .body(DeletionResult.class);
    }

    /**
     * Restores a deleted account with its recovery code. {@code POST /api/v1/account-recovery};
     * no sign-in (the account cannot sign in until restored).
     *
     * @param username     the username as typed
     * @param recoveryCode the code as typed
     * @throws org.springframework.web.client.HttpClientErrorException 400 when the code is not valid
     */
    public void recoverAccount(String username, String recoveryCode) {
        Map<String, String> body = new LinkedHashMap<>();
        body.put("username", username);
        body.put("recoveryCode", recoveryCode);
        restClient.post().uri("/api/v1/account-recovery")
                .contentType(MediaType.APPLICATION_JSON)
                .body(body)
                .retrieve()
                .toBodilessEntity();
    }

    /**
     * An account's profiles. {@code GET /api/v1/accounts/{accountId}/profiles} (docs/SPEC-R2.md 4.4).
     *
     * @param token     the access token
     * @param accountId the account (the signed-in user's id)
     * @return the profiles, oldest first
     */
    public List<ProfileInfo> listProfiles(String token, Long accountId) {
        return restClient.get().uri("/api/v1/accounts/{accountId}/profiles", accountId)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .retrieve()
                .body(new ParameterizedTypeReference<List<ProfileInfo>>() { });
    }

    /**
     * Creates a profile. {@code POST /api/v1/accounts/{accountId}/profiles}.
     *
     * @param token     the access token
     * @param accountId the account
     * @param name      the name typed in the form
     * @param avatarId  the chosen avatar
     * @throws org.springframework.web.client.HttpClientErrorException 400 (name or avatar) or 409 (a sixth)
     */
    public void createProfile(String token, Long accountId, String name, String avatarId) {
        restClient.post().uri("/api/v1/accounts/{accountId}/profiles", accountId)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .body(profileBody(name, avatarId))
                .retrieve()
                .toBodilessEntity();
    }

    /**
     * Renames a profile or changes its avatar. {@code PUT /api/v1/accounts/{accountId}/profiles/{profileId}}.
     *
     * @param token     the access token
     * @param accountId the account
     * @param profileId the profile
     * @param name      the new name
     * @param avatarId  the new avatar
     * @throws org.springframework.web.client.HttpClientErrorException 400 or 404
     */
    public void updateProfile(String token, Long accountId, Long profileId, String name, String avatarId) {
        restClient.put().uri("/api/v1/accounts/{accountId}/profiles/{profileId}", accountId, profileId)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .body(profileBody(name, avatarId))
                .retrieve()
                .toBodilessEntity();
    }

    /**
     * Deletes a profile. {@code DELETE /api/v1/accounts/{accountId}/profiles/{profileId}}.
     *
     * @param token     the access token
     * @param accountId the account
     * @param profileId the profile
     * @throws org.springframework.web.client.HttpClientErrorException 404 or 409 (the last profile)
     */
    public void deleteProfile(String token, Long accountId, Long profileId) {
        restClient.delete().uri("/api/v1/accounts/{accountId}/profiles/{profileId}", accountId, profileId)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .retrieve()
                .toBodilessEntity();
    }

    /**
     * Selects a profile for this sign-in. {@code POST .../profiles/{profileId}/select}.
     *
     * @param token        the access token
     * @param accountId    the account
     * @param profileId    the profile
     * @param refreshToken the sign-in's refresh token (from the gf_refresh cookie)
     * @return a new access token with {@code profileId}
     * @throws org.springframework.web.client.HttpClientErrorException 401 (bad refresh token) or 404
     */
    public SelectedProfileToken selectProfile(String token, Long accountId, Long profileId, String refreshToken) {
        Map<String, String> body = new LinkedHashMap<>();
        body.put("refreshToken", refreshToken);
        return restClient.post().uri("/api/v1/accounts/{accountId}/profiles/{profileId}/select", accountId, profileId)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .body(body)
                .retrieve()
                .body(SelectedProfileToken.class);
    }

    /**
     * @param name     a profile name
     * @param avatarId an avatar id
     * @return the JSON body {@code {"name","avatarId"}}
     */
    private Map<String, String> profileBody(String name, String avatarId) {
        Map<String, String> body = new LinkedHashMap<>();
        body.put("name", name);
        body.put("avatarId", avatarId);
        return body;
    }

    /**
     * One page (50 rows) of this service's audit log, newest first. {@code GET /api/v1/admin/audit}
     * (ADMIN only; docs/SPEC-R2.md section 3.2).
     *
     * @param token the administrator's access token
     * @param page  the page, from 0
     * @return the page
     */
    public AuditPage adminAudit(String token, int page) {
        return restClient.get().uri("/api/v1/admin/audit?page={page}&size=50", page)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .retrieve()
                .body(AuditPage.class);
    }
}
