package com.gameflix.catalog;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Fills an empty catalog with six genres and twelve sample games at startup.
 *
 * <p>Where it sits: Spring runs it once after startup. It writes through {@link GenreRepository}
 * and {@link GameRepository}; no controller is involved. It does nothing when games already exist.
 *
 * <p>Satisfies docs/SPEC.md section 6, "Seed data", and section 4 ("one DataSeeder class per
 * service ... that does nothing when the tables already hold rows"), M-07. The titles, companies
 * and image URLs are invented placeholders (D-23). The required special cases are:
 * <ul>
 *   <li>4 games at each tier (at least 3 required);</li>
 *   <li>"Ember Wastes Run": license ends 7 days after first startup (leaving soon);</li>
 *   <li>"Nebula Courier": license starts 30 days after first startup (hidden);</li>
 *   <li>"Frostline Siege Works": DRAFT (hidden);</li>
 *   <li>"Clockwork Greenhouse": permitted only in US; every other game in US, EU and UK.</li>
 * </ul>
 */
// @Component: Spring creates one instance; as an ApplicationRunner its run() is called at startup.
@Component
public class DataSeeder implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(DataSeeder.class);

    // The regions most games are permitted in.
    private static final Set<String> ALL_REGIONS = Set.of("US", "EU", "UK");

    // When every seeded game's first tier takes effect: long before any demo (SPEC-R2 6.1).
    private static final Instant SCHEDULE_START = Instant.parse("2000-01-01T00:00:00Z");

    private final GameRepository gameRepository;
    private final GenreRepository genreRepository;
    private final Clock clock;

    /**
     * @param gameRepository  writes games
     * @param genreRepository writes genres
     * @param clock           the moment of startup, which the license dates are measured from
     */
    public DataSeeder(GameRepository gameRepository, GenreRepository genreRepository, Clock clock) {
        this.gameRepository = gameRepository;
        this.genreRepository = genreRepository;
        this.clock = clock;
    }

    /**
     * Inserts the genres and games, unless the catalog already holds games.
     *
     * @param args the command-line arguments (not used)
     */
    @Override
    public void run(ApplicationArguments args) {
        // Do nothing on later starts, so restarting never duplicates or resets data.
        if (gameRepository.count() > 0) {
            return;
        }

        // Save the six genres and keep them by name, so the games below can refer to them.
        Map<String, Genre> genres = new HashMap<>();
        for (String name : List.of("Action", "Adventure", "RPG", "Strategy", "Puzzle", "Sports")) {
            genres.put(name, genreRepository.save(new Genre(name)));
        }

        // License dates are relative to the first startup, so "leaving soon" and "not yet
        // started" are true whenever the demo volume is created.
        Instant now = clock.instant();
        Instant longAgo = now.minus(Duration.ofDays(365));
        Instant farAhead = now.plus(Duration.ofDays(3 * 365));
        Instant inSevenDays = now.plus(Duration.ofDays(7));
        Instant inThirtyDays = now.plus(Duration.ofDays(30));

        List<Game> games = new ArrayList<>();

        // ---- Tier 1 (Essential)
        games.add(game("Lantern Moth Puzzleworks", "Light paper lanterns to guide moths through folding rooms.",
                "Paper Fold Studio", LocalDate.of(2026, 9, 12), 1, GameStatus.PUBLISHED,
                longAgo, farAhead, Set.of(genres.get("Puzzle")), ALL_REGIONS));
        games.add(game("Velocity Pebble Rally", "Race pebble-shaped cars down rain-soaked mountain roads.",
                "Gravel Bay Games", LocalDate.of(2026, 6, 3), 1, GameStatus.PUBLISHED,
                longAgo, farAhead, Set.of(genres.get("Sports"), genres.get("Action")), ALL_REGIONS));
        games.add(game("Clockwork Greenhouse", "Repair the gears of an old greenhouse to make it bloom again.",
                "Brass Sprout Interactive", LocalDate.of(2025, 11, 20), 1, GameStatus.PUBLISHED,
                longAgo, farAhead, Set.of(genres.get("Puzzle"), genres.get("Adventure")), Set.of("US")));
        games.add(game("Quiet Harbor Lights", "Keep a lighthouse running and help lost boats find their way.",
                "Low Tide Collective", LocalDate.of(2025, 4, 8), 1, GameStatus.PUBLISHED,
                longAgo, farAhead, Set.of(genres.get("Adventure"), genres.get("Puzzle")), ALL_REGIONS));

        // ---- Tier 2 (Premium)
        games.add(game("Ember Wastes Run", "Outrun a firestorm across a desert of glass.",
                "Cinder Path Works", LocalDate.of(2026, 3, 27), 2, GameStatus.PUBLISHED,
                longAgo, inSevenDays, Set.of(genres.get("Action"), genres.get("Adventure")), ALL_REGIONS));
        games.add(game("Iron Tideline Tactics", "Command a fleet of tide-powered ships in turn-based battles.",
                "Harbor Gate Software", LocalDate.of(2026, 1, 15), 2, GameStatus.PUBLISHED,
                longAgo, farAhead, Set.of(genres.get("Strategy")), ALL_REGIONS));
        games.add(game("Pitchside Legends 2049", "Manage a future football club from the youth team to the final.",
                "Corner Flag Labs", LocalDate.of(2025, 8, 30), 2, GameStatus.PUBLISHED,
                longAgo, farAhead, Set.of(genres.get("Sports")), ALL_REGIONS));
        games.add(game("Frostline Siege Works", "Design and defend a fortress through a winter that never ends.",
                "Northwall Forge", LocalDate.of(2026, 10, 2), 2, GameStatus.DRAFT,
                longAgo, farAhead, Set.of(genres.get("Strategy"), genres.get("Action")), ALL_REGIONS));

        // ---- Tier 3 (Ultimate)
        games.add(game("Starfall Cartographers", "Map a shattered sky and the islands that float in it.",
                "Long Orbit Studio", LocalDate.of(2026, 7, 19), 3, GameStatus.PUBLISHED,
                longAgo, farAhead, Set.of(genres.get("RPG"), genres.get("Adventure")), ALL_REGIONS));
        games.add(game("Hollow Crown of Vael", "Claim a cursed throne one difficult choice at a time.",
                "Grey Banner Games", LocalDate.of(2025, 12, 5), 3, GameStatus.PUBLISHED,
                longAgo, farAhead, Set.of(genres.get("RPG")), ALL_REGIONS));
        games.add(game("Rune Ledger Tactics", "Spend runes like coins in a war fought on a merchant's ledger.",
                "Inkwell Strategy House", LocalDate.of(2025, 2, 14), 3, GameStatus.PUBLISHED,
                longAgo, farAhead, Set.of(genres.get("RPG"), genres.get("Strategy")), ALL_REGIONS));
        games.add(game("Nebula Courier", "Deliver parcels between space stations before the jump gates close.",
                "Bright Wake Interactive", LocalDate.of(2026, 11, 28), 3, GameStatus.PUBLISHED,
                inThirtyDays, farAhead, Set.of(genres.get("Action")), ALL_REGIONS));

        // One tier-3 game becomes a tier-2 game 10 days after the first start (SPEC-R2 section 10),
        // so the "Moves to Premium on ..." line and the change itself can be shown.
        for (Game seeded : games) {
            if (seeded.getTitle().equals("Hollow Crown of Vael")) {
                // At midnight UTC, so the date the page shows is the moment it happens.
                seeded.addTierEntry(2, now.plus(Duration.ofDays(10)).truncatedTo(ChronoUnit.DAYS), now);
            }
        }

        gameRepository.saveAll(games);
        log.info("Seeded {} genres and {} games.", genres.size(), games.size());
    }

    /**
     * Builds one sample game. The slug, long description, publisher name and cover URL are made
     * from the other values, so each game above fits on a few lines.
     *
     * @return a new, not-yet-saved game
     */
    private Game game(String title, String shortDescription, String developer, LocalDate releaseDate,
                      int tierRank, GameStatus status, Instant licenseStart, Instant licenseEnd,
                      Set<Genre> genres, Set<String> regions) {
        // "Ember Wastes Run" → "ember-wastes-run". Locale.ROOT lower-cases the same way everywhere.
        String slug = title.toLowerCase(Locale.ROOT).replace(' ', '-');
        String longDescription = shortDescription
                + " This is a sample game invented for the GameFlix course project; it cannot really be played.";
        // A placeholder image service that draws the title on a plain background.
        String coverImage = "https://placehold.co/400x225?text=" + title.replace(' ', '+');
        // new HashSet: the entity needs sets it can change; Set.of(...) cannot be changed.
        Game newGame = new Game(title, slug, shortDescription, longDescription, "GameFlix Sample Publishing",
                developer, releaseDate, coverImage, status, licenseStart, licenseEnd,
                new HashSet<>(genres), new HashSet<>(regions));
        // The game's tier, in effect since 2000-01-01 (docs/SPEC-R2.md section 6.1).
        newGame.addTierEntry(tierRank, SCHEDULE_START, clock.instant());
        return newGame;
    }
}
