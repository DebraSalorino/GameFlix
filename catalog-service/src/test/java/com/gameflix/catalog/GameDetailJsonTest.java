package com.gameflix.catalog;

import com.gameflix.catalog.dto.GameDetailResponse;
import com.gameflix.catalog.dto.UpcomingTierChange;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.security.SecureRandom;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Base64;
import java.util.List;

import static org.hamcrest.Matchers.containsString;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Proves the JSON shape of {@code GET /api/v1/games/{gameId}}'s {@code upcomingTierChange}
 * (run 11-tier-schedule, spec.md AC-2; idea.md "Behavior" 4; docs/SPEC-R2.md section 6.1).
 *
 * <p>Where it sits: a "web slice" test. {@code @WebMvcTest} starts only the web layer for
 * {@link GameController} and Spring Security with {@link SecurityConfig}; {@link GameService} is
 * a Mockito stand-in, so no database. The detail endpoint is public, so no token is sent.
 */
// @WebMvcTest: start only the web layer for GameController.
// @Import(SecurityConfig.class): also load our security rules, which the web slice does not scan.
@WebMvcTest(GameController.class)
@Import(SecurityConfig.class)
class GameDetailJsonTest {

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

    // @MockitoBean: a Mockito stand-in for GameService, so each test chooses the detail record.
    @MockitoBean
    private GameService gameService;

    // @MockitoBean: run 14 lets GameController serve /games/popular from PlayHistoryService, so
    // the web slice needs a stand-in for it too (it is never called here).
    @MockitoBean
    private PlayHistoryService playHistoryService;

    private final MockMvc mockMvc;

    /**
     * @param mockMvc sends fake HTTP requests through the security filters and the controller
     */
    // @Autowired: in a test class, tells Spring to fill this constructor parameter.
    @Autowired
    GameDetailJsonTest(MockMvc mockMvc) {
        this.mockMvc = mockMvc;
    }

    /**
     * Rule AC-2: the detail JSON carries the upcoming tier change as
     * {@code {"tierRank":2,"effectiveFrom":"2026-12-17T00:00:00Z"}}.
     * Sends: GET /api/v1/games/7, where the service returns a tier-3 game moving to tier 2 on
     * 2026-12-17T00:00:00Z.
     * Expects: 200; upcomingTierChange.tierRank 2 and upcomingTierChange.effectiveFrom
     * "2026-12-17T00:00:00Z".
     */
    @Test
    void detail_withUpcomingChange_hasItInJson() throws Exception {
        when(gameService.getVisibleGame(7L)).thenReturn(detail(7L, 3,
                new UpcomingTierChange(2, Instant.parse("2026-12-17T00:00:00Z"))));

        mockMvc.perform(get("/api/v1/games/7"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.upcomingTierChange.tierRank").value(2))
                .andExpect(jsonPath("$.upcomingTierChange.effectiveFrom").value("2026-12-17T00:00:00Z"));
    }

    /**
     * Rule AC-2: a game without a future entry still has the key, with the value null.
     * Sends: GET /api/v1/games/8, where the service returns a game with no upcoming change.
     * Expects: 200; the key "upcomingTierChange" is present and null.
     */
    @Test
    void detail_withoutUpcomingChange_hasNullInJson() throws Exception {
        when(gameService.getVisibleGame(8L)).thenReturn(detail(8L, 1, null));

        mockMvc.perform(get("/api/v1/games/8"))
                .andExpect(status().isOk())
                // The raw text, so the test fails if the key is left out instead of written as null.
                .andExpect(content().string(containsString("\"upcomingTierChange\":null")));
    }

    /**
     * @return a detail record for a visible game with the given tier and upcoming change
     */
    private static GameDetailResponse detail(Long gameId, int tierRequired, UpcomingTierChange upcoming) {
        return new GameDetailResponse(gameId, "Some Game", "Short.", "https://placehold.co/400x225",
                List.of("Action"), tierRequired, false, "Long.", "Publisher", "Developer",
                LocalDate.of(2026, 1, 1), List.of("EU", "UK", "US"), upcoming, null);
    }
}
