package com.gameflix.subscription;

import com.gameflix.subscription.dto.CatalogAccessRules;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.ExpectedCount;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.io.IOException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withException;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

/**
 * Run 19, AC-1 (idea.md "Done when" 2): the access-rules cache inside {@link CatalogClient}
 * (docs/SPEC-R2.md section 7.7; REQ-ENT-025 to 027).
 *
 * <p>A fake Catalog ({@link MockRestServiceServer}) stands in for the real one, and a clock the
 * test moves forward by hand decides how old a cached entry is. MockRestServiceServer fails the
 * test on any request it was not told to expect, so "no further expectation" proves "Catalog was
 * not called".
 */
class CatalogClientCacheTest {

    // The first play of game 3 happens at 12:00:00 (idea.md, Behavior).
    private static final Instant NOON = Instant.parse("2026-12-08T12:00:00Z");

    // The cache lifetime, as gameflix.entitlement.cache-seconds defaults to.
    private static final long CACHE_SECONDS = 60;

    // The game of idea.md's example and the URL the client must call for it.
    private static final Long GAME_ID = 3L;
    private static final String RULES_URL = "http://catalog.test/api/v1/games/3/access-rules";

    // The caller's header, forwarded to Catalog unchanged.
    private static final String AUTH_HEADER = "Bearer test-token";

    // What the fake Catalog answers for game 3 (the fields of CatalogAccessRules).
    private static final String RULES_JSON = """
            {"gameId":3,"title":"Cached Game","tierRank":1,
             "licenseStart":"2026-01-01T00:00:00Z","licenseEnd":"2027-12-31T00:00:00Z",
             "permittedRegions":["US","EU","UK"]}
            """;

    private MutableClock clock;
    private RestClient.Builder builder;
    private MockRestServiceServer catalog;

    /** A fresh clock at 12:00:00 and a fake Catalog bound to a new builder for every test. */
    @BeforeEach
    void setUp() {
        clock = new MutableClock(NOON);
        builder = RestClient.builder();
        catalog = MockRestServiceServer.bindTo(builder).build();
    }

    /**
     * Rule (SPEC-R2 7.7): a fresh entry is used without calling Catalog.
     * Sends: getAccessRules(3) at 12:00:00, then again at 12:00:30.
     * Expects: exactly one request to Catalog (carrying the caller's header); both answers have
     * title "Cached Game".
     */
    @Test
    void freshEntry_isUsedWithoutCallingCatalog() {
        CatalogClient client = clientWithCacheSeconds(CACHE_SECONDS);
        catalog.expect(ExpectedCount.once(), requestTo(RULES_URL))
                .andExpect(header("Authorization", AUTH_HEADER))
                .andRespond(withSuccess(RULES_JSON, MediaType.APPLICATION_JSON));

        CatalogAccessRules first = client.getAccessRules(GAME_ID, AUTH_HEADER);
        clock.advance(Duration.ofSeconds(30));
        CatalogAccessRules second = client.getAccessRules(GAME_ID, AUTH_HEADER);

        assertEquals("Cached Game", first.title());
        assertEquals("Cached Game", second.title());
        catalog.verify();
    }

    /**
     * Rule (SPEC-R2 7.7): an entry older than the cache lifetime is fetched again.
     * Sends: getAccessRules(3) at 12:00:00, then at 12:01:01 (61 seconds later).
     * Expects: two requests to Catalog.
     */
    @Test
    void expiredEntry_isFetchedAgain() {
        CatalogClient client = clientWithCacheSeconds(CACHE_SECONDS);
        catalog.expect(ExpectedCount.times(2), requestTo(RULES_URL))
                .andRespond(withSuccess(RULES_JSON, MediaType.APPLICATION_JSON));

        client.getAccessRules(GAME_ID, AUTH_HEADER);
        clock.advance(Duration.ofSeconds(61));
        CatalogAccessRules refetched = client.getAccessRules(GAME_ID, AUTH_HEADER);

        assertEquals(GAME_ID, refetched.gameId());
        catalog.verify();
    }

    /**
     * Rule (SPEC-R2 7.7, REQ-ENT-026): while an entry is fresh no request is made at all, so
     * Catalog being down after the first fetch does not matter. (The fake Catalog offers no second
     * answer, so any second call would fail the test; the real outage is shown by the flow check's
     * check_rules_cache. Run 19 review: wording made exact.)
     * Sends: getAccessRules(3) at 12:00:00 (Catalog answers 200); getAccessRules(3) again at 12:00:30.
     * Expects: the second call returns the cached rules; only the first request reached Catalog.
     */
    @Test
    void catalogDown_withFreshEntry_servesTheEntry() {
        CatalogClient client = clientWithCacheSeconds(CACHE_SECONDS);
        catalog.expect(ExpectedCount.once(), requestTo(RULES_URL))
                .andRespond(withSuccess(RULES_JSON, MediaType.APPLICATION_JSON));
        client.getAccessRules(GAME_ID, AUTH_HEADER);

        clock.advance(Duration.ofSeconds(30));
        CatalogAccessRules served = client.getAccessRules(GAME_ID, AUTH_HEADER);

        assertEquals("Cached Game", served.title());
        assertEquals(1, served.tierRank());
        catalog.verify();
    }

    /**
     * Run 19 review. EDGE CASE. Rule (SPEC-R2 7.7): an entry is fresh for less than 60 seconds;
     * at exactly 60 seconds it is fetched again.
     * Sends: getAccessRules(3) at 12:00:00, then at exactly 12:01:00.
     * Expects: two requests to Catalog.
     */
    @Test
    void entryExactlySixtySecondsOld_isFetchedAgain() {
        CatalogClient client = clientWithCacheSeconds(CACHE_SECONDS);
        catalog.expect(ExpectedCount.times(2), requestTo(RULES_URL))
                .andRespond(withSuccess(RULES_JSON, MediaType.APPLICATION_JSON));

        client.getAccessRules(GAME_ID, AUTH_HEADER);
        clock.advance(Duration.ofSeconds(60));
        client.getAccessRules(GAME_ID, AUTH_HEADER);

        catalog.verify();
    }

    /**
     * EDGE CASE. Rule (SPEC-R2 7.7; "never grant on missing information"): Catalog down and no
     * entry → 503 with the spec's message.
     * Sends: getAccessRules(3) at 12:00:00 while Catalog answers 500; then (new client) while the
     * connection fails with an IOException.
     * Expects: ApiException 503 "GameFlix cannot check access right now. Please try again." both
     * times.
     */
    @Test
    void catalogDown_withNoEntry_is503() {
        CatalogClient client = clientWithCacheSeconds(CACHE_SECONDS);
        catalog.expect(ExpectedCount.once(), requestTo(RULES_URL))
                .andRespond(withStatus(HttpStatus.INTERNAL_SERVER_ERROR));

        ApiException serverError = assertThrows(ApiException.class,
                () -> client.getAccessRules(GAME_ID, AUTH_HEADER));

        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, serverError.getStatus());
        assertEquals("GameFlix cannot check access right now. Please try again.", serverError.getMessage());
        catalog.verify();

        RestClient.Builder secondBuilder = RestClient.builder();
        MockRestServiceServer secondCatalog = MockRestServiceServer.bindTo(secondBuilder).build();
        CatalogClient secondClient = new CatalogClient("http://catalog.test", clock, CACHE_SECONDS, secondBuilder);
        secondCatalog.expect(ExpectedCount.once(), requestTo(RULES_URL))
                .andRespond(withException(new IOException("Connection refused")));

        ApiException unreachable = assertThrows(ApiException.class,
                () -> secondClient.getAccessRules(GAME_ID, AUTH_HEADER));

        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, unreachable.getStatus());
        assertEquals("GameFlix cannot check access right now. Please try again.", unreachable.getMessage());
        secondCatalog.verify();
    }

    /**
     * EDGE CASE. Rule (contract: "any stale entry is not used"): an entry fetched 61 seconds ago is
     * not served when Catalog is down.
     * Sends: getAccessRules(3) at 12:00:00 (200); at 12:01:01 Catalog answers 500.
     * Expects: ApiException 503 with the spec's message; two requests reached Catalog.
     */
    @Test
    void staleEntry_isNotServed_whenCatalogIsDown() {
        CatalogClient client = clientWithCacheSeconds(CACHE_SECONDS);
        catalog.expect(ExpectedCount.once(), requestTo(RULES_URL))
                .andRespond(withSuccess(RULES_JSON, MediaType.APPLICATION_JSON));
        catalog.expect(ExpectedCount.once(), requestTo(RULES_URL))
                .andRespond(withStatus(HttpStatus.INTERNAL_SERVER_ERROR));
        client.getAccessRules(GAME_ID, AUTH_HEADER);

        clock.advance(Duration.ofSeconds(61));
        ApiException error = assertThrows(ApiException.class,
                () -> client.getAccessRules(GAME_ID, AUTH_HEADER));

        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, error.getStatus());
        assertEquals("GameFlix cannot check access right now. Please try again.", error.getMessage());
        catalog.verify();
    }

    /**
     * Rule (SPEC-R2 7.7): a 404 from Catalog is passed on and never cached.
     * Sends: getAccessRules(3) twice at 12:00:00; Catalog answers 404 both times.
     * Expects: ApiException 404 "Game not found" both times; two requests reached Catalog.
     */
    @Test
    void notFound_isNotCached() {
        CatalogClient client = clientWithCacheSeconds(CACHE_SECONDS);
        catalog.expect(ExpectedCount.times(2), requestTo(RULES_URL))
                .andRespond(withStatus(HttpStatus.NOT_FOUND));

        ApiException first = assertThrows(ApiException.class, () -> client.getAccessRules(GAME_ID, AUTH_HEADER));
        ApiException second = assertThrows(ApiException.class, () -> client.getAccessRules(GAME_ID, AUTH_HEADER));

        assertEquals(HttpStatus.NOT_FOUND, first.getStatus());
        assertEquals("Game not found", first.getMessage());
        assertEquals(HttpStatus.NOT_FOUND, second.getStatus());
        catalog.verify();
    }

    /**
     * Rule (contract: cache-seconds 0 turns the cache off): every call reaches Catalog.
     * Sends: getAccessRules(3) twice at the same moment with cache-seconds 0.
     * Expects: two requests reached Catalog.
     */
    @Test
    void cacheSecondsZero_alwaysCallsCatalog() {
        CatalogClient client = clientWithCacheSeconds(0);
        catalog.expect(ExpectedCount.times(2), requestTo(RULES_URL))
                .andRespond(withSuccess(RULES_JSON, MediaType.APPLICATION_JSON));

        client.getAccessRules(GAME_ID, AUTH_HEADER);
        client.getAccessRules(GAME_ID, AUTH_HEADER);

        catalog.verify();
    }

    // ------------------------------------------------------------------ helpers

    /**
     * @param cacheSeconds the cache lifetime to test with
     * @return a client bound to this test's fake Catalog and clock
     */
    private CatalogClient clientWithCacheSeconds(long cacheSeconds) {
        return new CatalogClient("http://catalog.test", clock, cacheSeconds, builder);
    }

    /**
     * A clock the test moves forward by hand ({@link Clock#fixed} cannot move), so one client can
     * be asked at 12:00:00 and again at 12:00:30.
     */
    private static final class MutableClock extends Clock {

        private Instant now;

        /** @param start the moment the clock says until it is advanced */
        MutableClock(Instant start) {
            this.now = start;
        }

        /** @param step how far to move the clock forward */
        void advance(Duration step) {
            now = now.plus(step);
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }
}
