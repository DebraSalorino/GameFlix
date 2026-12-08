package com.gameflix.catalog;

import com.gameflix.catalog.dto.GameRowsResponse;
import com.gameflix.catalog.dto.GameSummaryResponse;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.security.SecureRandom;
import java.time.LocalDate;
import java.util.Base64;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Proves {@code GET /api/v1/games/rows} is public and answers the four home page rows (run
 * 31-catalog-data, spec.md AC-7 and "Contract", Rows).
 *
 * <p>Where it sits: a "web slice" test. {@code @WebMvcTest} starts only the web layer for
 * {@link GameController} and Spring Security with {@link SecurityConfig}; {@link GameService} and
 * {@link PlayHistoryService} are Mockito stand-ins, so no database. No token is sent.
 *
 * <p>Why 200 and not just "not 401": the literal path {@code /rows} also fits the public pattern
 * {@code /api/v1/games/{gameId}}, so only a real answer from the rows endpoint proves the route.
 */
// @WebMvcTest: start only the web layer for GameController.
// @Import(SecurityConfig.class): also load our security rules, which the web slice does not scan.
@WebMvcTest(GameController.class)
@Import(SecurityConfig.class)
class GameRowsSecurityTest {

    /**
     * Gives this test run its own random JWT secret and the current key id "k1", which
     * SecurityConfig needs to start.
     *
     * @param registry where test-only property values are registered
     */
    // @DynamicPropertySource: sets properties before the application context starts.
    @DynamicPropertySource
    static void jwtSecret(DynamicPropertyRegistry registry) {
        byte[] randomBytes = new byte[32];
        new SecureRandom().nextBytes(randomBytes);
        String base64Secret = Base64.getEncoder().encodeToString(randomBytes);
        registry.add("gameflix.jwt.secret", () -> base64Secret);
        registry.add("gameflix.jwt.key-id", () -> "k1");
    }

    // @MockitoBean: Mockito stand-ins for the two services GameController uses.
    @MockitoBean
    private GameService gameService;

    @MockitoBean
    private PlayHistoryService playHistoryService;

    private final MockMvc mockMvc;

    /**
     * @param mockMvc sends fake HTTP requests through the security filters and the controller
     */
    // @Autowired: in a test class, tells Spring to fill this constructor parameter.
    @Autowired
    GameRowsSecurityTest(MockMvc mockMvc) {
        this.mockMvc = mockMvc;
    }

    /**
     * Rule AC-7: the rows endpoint is public, and the controller fills "popular" from
     * PlayHistoryService.popular(12).
     * Sends: GET /api/v1/games/rows with no token; popular(12) returns one game; GameService.rows
     * returns a featured game, one newest, one leaving soon and that popular list.
     * Expects: 200; featured.title "Ember Wastes Run" with its slug and leavingOn; newest,
     * leavingSoon and popular each hold one game; popular(12) was asked for; the detail lookup is
     * never used.
     */
    @Test
    void rows_withoutToken_isPublic() throws Exception {
        GameSummaryResponse ember = new GameSummaryResponse(5L, "Ember Wastes Run", "Short.",
                "/covers/ember-wastes-run.jpg", List.of("Action"), 2, true, "ember-wastes-run",
                LocalDate.of(2026, 12, 15));
        GameSummaryResponse lantern = new GameSummaryResponse(1L, "Lantern Moth Puzzleworks", "Short.",
                "/covers/lantern-moth-puzzleworks.jpg", List.of("Puzzle"), 1, false,
                "lantern-moth-puzzleworks", null);
        List<GameSummaryResponse> popular = List.of(lantern);
        when(playHistoryService.popular(12)).thenReturn(popular);
        when(gameService.rows(any())).thenReturn(new GameRowsResponse(ember, List.of(lantern), List.of(ember), popular));

        mockMvc.perform(get("/api/v1/games/rows"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.featured.title").value("Ember Wastes Run"))
                .andExpect(jsonPath("$.featured.slug").value("ember-wastes-run"))
                .andExpect(jsonPath("$.featured.leavingOn").value("2026-12-15"))
                .andExpect(jsonPath("$.newest.length()").value(1))
                .andExpect(jsonPath("$.leavingSoon.length()").value(1))
                .andExpect(jsonPath("$.popular.length()").value(1))
                .andExpect(jsonPath("$.popular[0].slug").value("lantern-moth-puzzleworks"));

        verify(playHistoryService).popular(12);
        verify(gameService, never()).getVisibleGame(anyLong());
    }
}
