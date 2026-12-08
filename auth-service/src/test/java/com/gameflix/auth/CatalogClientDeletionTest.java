package com.gameflix.auth;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.net.ConnectException;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withException;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withNoContent;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;

/**
 * Tests Auth's internal delete call to Catalog with a fake server (run 24-account-deletion,
 * spec.md contract {@code CatalogClient}, AC-3; docs/SPEC-R2.md section 4.6; REQ-DAT-013).
 *
 * <p>Where it sits: no Spring. {@link MockRestServiceServer} stands in for the Catalog Service:
 * it checks each request the client sends and answers with what the test chose.
 */
class CatalogClientDeletionTest {

    /**
     * Rule AC-3 (spec.md contract): the internal delete is DELETE
     * /api/v1/internal/users/12/data with the service token.
     * Sends: deleteUserData("service-token", 12); the fake Catalog answers 204.
     * Expects: exactly that one request; no exception.
     */
    @Test
    void deleteUserData_sendsDeleteWithServiceToken() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer catalog = MockRestServiceServer.bindTo(builder).build();
        CatalogClient client = new CatalogClient("http://catalog.test", builder);
        catalog.expect(requestTo("http://catalog.test/api/v1/internal/users/12/data"))
                .andExpect(method(HttpMethod.DELETE))
                .andExpect(header("Authorization", "Bearer service-token"))
                .andRespond(withNoContent());

        client.deleteUserData("service-token", 12L);

        catalog.verify();
    }

    /**
     * Rule AC-3 (idea.md failure cases: one service failing → the account is retried later):
     * an error answer is reported as DeletionUnavailableException.
     * Sends: deleteUserData with the fake Catalog answering 500.
     * Expects: DeletionUnavailableException.
     */
    @Test
    void deleteUserData_errorAnswer_throwsDeletionUnavailable() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer catalog = MockRestServiceServer.bindTo(builder).build();
        CatalogClient client = new CatalogClient("http://catalog.test", builder);
        catalog.expect(requestTo("http://catalog.test/api/v1/internal/users/12/data"))
                .andRespond(withStatus(HttpStatus.INTERNAL_SERVER_ERROR));

        assertThrows(DeletionUnavailableException.class, () -> client.deleteUserData("s", 12L));
    }

    /**
     * Rule AC-3: Catalog not reachable at all.
     * Sends: deleteUserData with the fake server failing the connection.
     * Expects: DeletionUnavailableException.
     */
    @Test
    void deleteUserData_unreachable_throwsDeletionUnavailable() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer catalog = MockRestServiceServer.bindTo(builder).build();
        CatalogClient client = new CatalogClient("http://catalog.test", builder);
        catalog.expect(requestTo("http://catalog.test/api/v1/internal/users/12/data"))
                .andRespond(withException(new ConnectException("Connection refused")));

        assertThrows(DeletionUnavailableException.class, () -> client.deleteUserData("s", 12L));
    }
}
