package com.gameflix.catalog;

import com.gameflix.catalog.dto.GameDetailResponse;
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

import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Proves {@code GET /api/v1/games/popular} is public and answers a JSON array, and that it does
 * not hide {@code GET /api/v1/games/{gameId}} (run 14-play-history, spec.md AC-2; idea.md
 * "Behavior" 3; docs/SPEC-R2.md section 6.3; REQ-CAT-019).
 *
 * <p>Where it sits: a "web slice" test. {@code @WebMvcTest} starts only the web layer for
 * {@link GameController} and Spring Security with {@link SecurityConfig}; {@link GameService} and
 * {@link PlayHistoryService} are Mockito stand-ins, so no database. No token is sent.
 */
// @WebMvcTest: start only the web layer for GameController.
// @Import(SecurityConfig.class): also load our security rules, which the web slice does not scan.
@WebMvcTest(GameController.class)
@Import(SecurityConfig.class)
class PopularGamesJsonTest {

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

    // @MockitoBean: Mockito stand-ins for the two services GameController may use.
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
    PopularGamesJsonTest(MockMvc mockMvc) {
        this.mockMvc = mockMvc;
    }

    /**
     * Rule AC-2: popular is public and a JSON array of game summaries.
     * Sends: GET /api/v1/games/popular with no token; PlayHistoryService.popular() returns games
     * 3 and 2.
     * Expects: 200; [0].gameId 3 with its title, [1].gameId 2; the detail lookup is never used.
     */
    @Test
    void popular_withoutToken_returnsArray() throws Exception {
        when(playHistoryService.popular()).thenReturn(List.of(
                new GameSummaryResponse(3L, "Charlie", "Short.", "https://placehold.co/400x225",
                        List.of("Action"), 1, false, "charlie", null),
                new GameSummaryResponse(2L, "Bravo", "Short.", "https://placehold.co/400x225",
                        List.of("Puzzle"), 2, false, "bravo", null)));

        mockMvc.perform(get("/api/v1/games/popular"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].gameId").value(3))
                .andExpect(jsonPath("$[0].title").value("Charlie"))
                .andExpect(jsonPath("$[1].gameId").value(2));

        verify(gameService, never()).getVisibleGame(anyLong());
    }

    /**
     * Rule AC-2: with nothing to show, popular is an empty array, not an error.
     * Sends: GET /api/v1/games/popular with no token; popular() returns an empty list.
     * Expects: 200 and [].
     */
    @Test
    void popular_empty_returnsEmptyArray() throws Exception {
        when(playHistoryService.popular()).thenReturn(List.of());

        mockMvc.perform(get("/api/v1/games/popular"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));
    }

    /**
     * Rule (no regression): the new literal path does not shadow the detail path.
     * Sends: GET /api/v1/games/5 with no token; GameService returns game 5.
     * Expects: 200 with gameId 5; popular() is never called.
     */
    @Test
    void detail_stillWorks() throws Exception {
        when(gameService.getVisibleGame(5L)).thenReturn(new GameDetailResponse(5L, "Echo", "Short.",
                "https://placehold.co/400x225", List.of("Action"), 1, false, "Long.", "Publisher", "Developer",
                LocalDate.of(2026, 1, 1), List.of("EU", "UK", "US"), null, null));

        mockMvc.perform(get("/api/v1/games/5"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.gameId").value(5))
                .andExpect(jsonPath("$.title").value("Echo"));

        verify(playHistoryService, never()).popular();
    }
}
