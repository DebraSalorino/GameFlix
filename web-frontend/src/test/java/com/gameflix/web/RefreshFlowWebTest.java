package com.gameflix.web;

import com.gameflix.web.dto.GamePage;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Proves a whole page request with only the refresh cookie (run 06-refresh-tokens, spec.md AC-7;
 * idea.md "Done when" 4; docs/SPEC-R2.md section 8.1).
 *
 * <p>Where it sits: a Spring MVC "slice" test. It starts the web layer only (the catalog page
 * controller, the error handler, the refresh interceptor and its registration, and Thymeleaf), with
 * Mockito stand-ins for the three service clients, and sends GET / through MockMvc. No server,
 * network or other service is involved.
 */
// @WebMvcTest(CatalogPageController.class): start only the web layer, with this one controller.
@WebMvcTest(CatalogPageController.class)
// @Import: also create these beans in the slice (the cookie helper, the interceptor, the
// configuration that registers it, and the advice that puts signedIn in the model).
// (run 08: WebConfig now also registers RateLimitInterceptor, which needs RateLimiter.)
// (run 10: ServiceErrorHandler now needs ProfileCheck.)
@Import({TokenCookie.class, RefreshInterceptor.class, WebConfig.class, ServiceErrorHandler.class, RateLimitInterceptor.class, RateLimiter.class,
        ProfileCheck.class})
class RefreshFlowWebTest {

    // @MockitoBean: puts a Mockito stand-in into the Spring context in place of the real client.
    @MockitoBean
    private AuthClient authClient;

    @MockitoBean
    private CatalogClient catalogClient;

    @MockitoBean
    private SubscriptionClient subscriptionClient;

    private final MockMvc mockMvc;

    /**
     * Receives the slice's MockMvc, which sends fake requests through the interceptor and controller.
     *
     * @param mockMvc the fake HTTP client
     */
    // @Autowired: in a test class, Spring needs this to know it should fill the constructor parameters.
    @Autowired
    RefreshFlowWebTest(MockMvc mockMvc) {
        this.mockMvc = mockMvc;
    }

    /**
     * Rule AC-7: a page request with only gf_refresh ends with both cookies set and the page
     * rendered, signed in.
     * Sends: GET / with Accept text/html and the single cookie gf_refresh=R; Auth's refresh answers
     * access "new.access" and refresh "R2"; Catalog returns an empty page and no genres.
     * Expects: 200; two Set-Cookie headers, one for gf_token and one for gf_refresh; the HTML
     * contains "Sign out" (the navigation counts the refreshed token as signed in for this request).
     */
    @Test
    void homePage_withOnlyRefreshCookie_setsBothCookies_andRendersSignedIn() throws Exception {
        when(authClient.refresh("R")).thenReturn(RefreshInterceptorTest.refreshed());
        when(catalogClient.searchGames(any(), any(), any(), any(), any()))
                .thenReturn(new GamePage(List.of(), 0, 12, 0, 0));
        when(catalogClient.listGenres()).thenReturn(List.of());

        MvcResult result = mockMvc.perform(get("/")
                        .cookie(new Cookie("gf_refresh", "R"))
                        .accept(MediaType.TEXT_HTML))
                .andExpect(status().isOk())
                .andReturn();

        List<String> setCookies = result.getResponse().getHeaders("Set-Cookie");
        assertEquals(2, setCookies.size(), "expected gf_token and gf_refresh: " + setCookies);
        assertTrue(anyStartsWith(setCookies, "gf_token=new.access;"), "gf_token cookie missing: " + setCookies);
        assertTrue(anyStartsWith(setCookies, "gf_refresh=R2;"), "gf_refresh cookie missing: " + setCookies);

        String html = result.getResponse().getContentAsString();
        assertTrue(html.contains("Sign out"), "the page should show the signed-in navigation");
    }

    /** @return true when one of the headers starts with the prefix */
    private static boolean anyStartsWith(List<String> headers, String prefix) {
        for (String header : headers) {
            if (header.startsWith(prefix)) {
                return true;
            }
        }
        return false;
    }
}
