package com.gameflix.catalog;

import jakarta.persistence.CascadeType;
import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.JoinTable;
import jakarta.persistence.ManyToMany;
import jakarta.persistence.OneToMany;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

import java.time.Instant;
import java.time.LocalDate;
import java.util.HashSet;
import java.util.Set;

/**
 * One game in the catalog, stored as one row of the table {@code game}, plus its rows in
 * {@code game_genre} and {@code game_region}.
 *
 * <p>Where it sits: controller → {@link GameService} → {@link GameRepository} → <b>database</b>.
 * Controllers never return this class; {@link GameService} copies it into response records.
 * Only {@link GameService} reads the tier rank (rule E-2: everything else asks
 * {@link GameService#currentTierRank}).
 *
 * <p>Satisfies docs/SPEC.md section 6 (tables {@code game}, {@code game_genre},
 * {@code game_region}; {@code @ManyToMany} to Genre and an {@code @ElementCollection} of region
 * codes; publisher and developer as plain strings, see docs/TECH_DEBT.md) and M-03.
 */
@Entity
@Table(name = "game", uniqueConstraints = @UniqueConstraint(name = "uk_game_slug", columnNames = "slug"))
public class Game {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "title", nullable = false, length = 120)
    private String title;

    // A URL-friendly form of the title, for example "lantern-keep". Unique.
    @Column(name = "slug", nullable = false, length = 120)
    private String slug;

    @Column(name = "short_description", nullable = false, length = 255)
    private String shortDescription;

    // columnDefinition = "TEXT": a long text column instead of VARCHAR(255).
    @Column(name = "long_description", nullable = false, columnDefinition = "TEXT")
    private String longDescription;

    // Plain strings; the ERD's company table is not built (docs/TECH_DEBT.md TD-04).
    @Column(name = "publisher", nullable = false, length = 120)
    private String publisher;

    @Column(name = "developer", nullable = false, length = 120)
    private String developer;

    // LocalDate: a date with no time of day.
    @Column(name = "release_date", nullable = false)
    private LocalDate releaseDate;

    // A placeholder image URL; no image files are stored (docs/SPEC.md section 6).
    @Column(name = "cover_image", nullable = false, length = 255)
    private String coverImage;

    // @Enumerated(STRING): store the name ("PUBLISHED"), not a number. VARCHAR(20), not a MySQL
    // ENUM, so a new status needs no schema change (rule E-4).
    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, columnDefinition = "VARCHAR(20)")
    private GameStatus status;

    // The licensing window: the game may be shown and played from licenseStart (included) until
    // licenseEnd (excluded). Instant: a moment in time, always UTC.
    @Column(name = "license_start", nullable = false)
    private Instant licenseStart;

    @Column(name = "license_end", nullable = false)
    private Instant licenseEnd;

    // @ManyToMany: a game has several genres and a genre has several games. @JoinTable names the
    // link table game_genre and its two columns. A Set (not a List) gives the join table a
    // composite primary key (game_id, genre_id). FetchType.EAGER loads the genres with the game,
    // so they can be read after the database transaction has closed (open-in-view is off).
    @ManyToMany(fetch = FetchType.EAGER)
    @JoinTable(
            name = "game_genre",
            joinColumns = @JoinColumn(name = "game_id"),
            inverseJoinColumns = @JoinColumn(name = "genre_id"))
    private Set<Genre> genres = new HashSet<>();

    // @ElementCollection: a set of plain values (region codes such as "US") kept in their own
    // table, game_region (game_id, region_code). @CollectionTable names that table.
    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "game_region", joinColumns = @JoinColumn(name = "game_id"))
    @Column(name = "region_code", nullable = false, length = 2)
    private Set<String> permittedRegions = new HashSet<>();

    // @OneToMany(mappedBy = "game"): the game's tier-schedule entries (table tier_schedule, run 11).
    // cascade ALL: saving the game saves new entries. EAGER: loaded with the game, like genres.
    // Read only by GameService (rule E-2).
    @OneToMany(mappedBy = "game", cascade = CascadeType.ALL, fetch = FetchType.EAGER)
    private Set<TierScheduleEntry> tierSchedule = new HashSet<>();

    /** Empty constructor that JPA needs to build a Game when it loads a row. */
    protected Game() {
    }

    /**
     * Creates a new, not-yet-saved game. Used by {@link DataSeeder} and by the tests.
     *
     * @param title            the display title
     * @param slug             the unique URL-friendly name
     * @param shortDescription one line for the catalog grid
     * @param longDescription  the full text for the detail page
     * @param publisher        the publisher's name
     * @param developer        the developer's name
     * @param releaseDate      the release date (newest is listed first)
     * @param coverImage       a placeholder image URL
     * @param status           DRAFT, PUBLISHED or ARCHIVED
     * @param licenseStart     first moment the game may be shown
     * @param licenseEnd       first moment the game may no longer be shown
     * @param genres           the game's genres
     * @param permittedRegions the region codes where the game may be played
     */
    public Game(String title, String slug, String shortDescription, String longDescription,
                String publisher, String developer, LocalDate releaseDate, String coverImage,
                GameStatus status, Instant licenseStart, Instant licenseEnd,
                Set<Genre> genres, Set<String> permittedRegions) {
        this.title = title;
        this.slug = slug;
        this.shortDescription = shortDescription;
        this.longDescription = longDescription;
        this.publisher = publisher;
        this.developer = developer;
        this.releaseDate = releaseDate;
        this.coverImage = coverImage;
        this.status = status;
        this.licenseStart = licenseStart;
        this.licenseEnd = licenseEnd;
        this.genres = genres;
        this.permittedRegions = permittedRegions;
    }

    /** @return the database id */
    public Long getId() {
        return id;
    }

    /** @return the display title */
    public String getTitle() {
        return title;
    }

    /** @return the URL-friendly name */
    public String getSlug() {
        return slug;
    }

    /** @return the one-line description */
    public String getShortDescription() {
        return shortDescription;
    }

    /** @return the full description */
    public String getLongDescription() {
        return longDescription;
    }

    /** @return the publisher's name */
    public String getPublisher() {
        return publisher;
    }

    /** @return the developer's name */
    public String getDeveloper() {
        return developer;
    }

    /** @return the release date */
    public LocalDate getReleaseDate() {
        return releaseDate;
    }

    /** @return the placeholder cover image URL */
    public String getCoverImage() {
        return coverImage;
    }

    /**
     * The tier schedule. Rule E-2: read it only in {@link GameService}.
     *
     * @return every entry, in no particular order
     */
    public Set<TierScheduleEntry> getTierSchedule() {
        return tierSchedule;
    }

    /**
     * Adds a tier-schedule entry (saved together with the game).
     *
     * @param tierRank      1, 2 or 3
     * @param effectiveFrom when it takes effect
     * @param createdAt     when it was made
     */
    public void addTierEntry(int tierRank, Instant effectiveFrom, Instant createdAt) {
        tierSchedule.add(new TierScheduleEntry(this, tierRank, effectiveFrom, createdAt));
    }

    /**
     * Removes a tier-schedule entry from the game's in-memory set (the caller deletes the row).
     *
     * @param entry the entry
     */
    public void removeTierEntry(TierScheduleEntry entry) {
        tierSchedule.remove(entry);
    }

    /**
     * Changes the editable details of a game (docs/SPEC-R2.md section 6.6). Status and tier schedule
     * change through their own methods.
     *
     * @param title            the title
     * @param slug             the URL name
     * @param shortDescription one line
     * @param longDescription  the full text
     * @param publisher        the publisher
     * @param developer        the developer
     * @param releaseDate      the release date
     * @param coverImage       the image URL
     * @param genres           the genres
     * @param permittedRegions the region codes
     * @param licenseStart     the license start
     * @param licenseEnd       the license end
     */
    public void updateDetails(String title, String slug, String shortDescription, String longDescription,
                              String publisher, String developer, LocalDate releaseDate, String coverImage,
                              Set<Genre> genres, Set<String> permittedRegions, Instant licenseStart,
                              Instant licenseEnd) {
        this.title = title;
        this.slug = slug;
        this.shortDescription = shortDescription;
        this.longDescription = longDescription;
        this.publisher = publisher;
        this.developer = developer;
        this.releaseDate = releaseDate;
        this.coverImage = coverImage;
        this.genres = genres;
        this.permittedRegions = permittedRegions;
        this.licenseStart = licenseStart;
        this.licenseEnd = licenseEnd;
    }

    /**
     * Publishes, archives or returns the game to draft (docs/SPEC-R2.md section 6.6).
     *
     * @param newStatus DRAFT, PUBLISHED or ARCHIVED
     */
    public void changeStatus(GameStatus newStatus) {
        this.status = newStatus;
    }

    /**
     * Ends the license now, so the game leaves the public catalog (REQ-ADM-010).
     *
     * @param now the current moment
     */
    public void delist(Instant now) {
        this.licenseEnd = now;
    }

    /** @return DRAFT, PUBLISHED or ARCHIVED */
    public GameStatus getStatus() {
        return status;
    }

    /** @return the start of the licensing window (included) */
    public Instant getLicenseStart() {
        return licenseStart;
    }

    /** @return the end of the licensing window (excluded) */
    public Instant getLicenseEnd() {
        return licenseEnd;
    }

    /** @return the game's genres */
    public Set<Genre> getGenres() {
        return genres;
    }

    /** @return the region codes where the game may be played, for example US, EU, UK */
    public Set<String> getPermittedRegions() {
        return permittedRegions;
    }
}
