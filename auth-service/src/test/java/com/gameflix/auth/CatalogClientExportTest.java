package com.gameflix.auth;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

/**
 * Tests {@link CatalogClient#exportMyData(String)} with a fake Catalog (run 23-data-export,
 * spec.md contract {@code CatalogClient}, AC-2). The library-delete call keeps its own tests in
 * {@link CatalogClientTest}.
 */
class CatalogClientExportTest {

    /**
     * Rule AC-2 (spec.md contract): the export call is a GET to /api/v1/me/export with the
     * user's own token, and returns Catalog's JSON object as a map.
     * Sends: exportMyData("user-token"); the fake Catalog answers 200
     * {"favorites":[],"playHistory":[]}.
     * Expects: one GET with "Bearer user-token"; the map has the two keys.
     */
    @Test
    void exportMyData_sendsTokenAndReturnsTheMap() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer catalog = MockRestServiceServer.bindTo(builder).build();
        CatalogClient client = new CatalogClient("http://catalog.test", builder);
        catalog.expect(requestTo("http://catalog.test/api/v1/me/export"))
                .andExpect(method(HttpMethod.GET))
                .andExpect(header("Authorization", "Bearer user-token"))
                .andRespond(withSuccess("{\"favorites\":[],\"playHistory\":[]}", MediaType.APPLICATION_JSON));

        Map<String, Object> answer = client.exportMyData("user-token");

        catalog.verify();
        assertEquals(List.of(), answer.get("favorites"));
        assertEquals(List.of(), answer.get("playHistory"));
    }

    /**
     * Rule AC-2 (idea.md failure cases): an error answer from Catalog means no export.
     * Sends: exportMyData with the fake Catalog answering 500.
     * Expects: ExportUnavailableException (not CatalogUnavailableException, which is the
     * profile-delete failure).
     */
    @Test
    void exportMyData_errorAnswer_throwsExportUnavailable() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer catalog = MockRestServiceServer.bindTo(builder).build();
        CatalogClient client = new CatalogClient("http://catalog.test", builder);
        catalog.expect(requestTo("http://catalog.test/api/v1/me/export"))
                .andRespond(withStatus(HttpStatus.INTERNAL_SERVER_ERROR));

        assertThrows(ExportUnavailableException.class, () -> client.exportMyData("t"));
    }
}
