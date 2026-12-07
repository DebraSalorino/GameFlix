package com.gameflix.catalog;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

/**
 * Reads and writes {@link Game} rows.
 *
 * <p>Where it sits: controller → {@link GameService} → <b>repository</b> → database. Spring Data
 * JPA writes the implementation at startup. Inherited methods used: {@code findById},
 * {@code count}, {@code saveAll}.
 *
 * <p>Satisfies docs/SPEC.md section 6 ("Newest release_date first"). Filtering is done in
 * {@link GameService}, so the rules can be unit-tested with this repository mocked.
 */
// JpaRepository<Game, Long>: a repository of Game objects whose primary key is a Long.
public interface GameRepository extends JpaRepository<Game, Long> {

    /**
     * Every game, newest release first; games released on the same day are ordered by id so the
     * order never changes between requests. Spring builds the query from the method name.
     *
     * @return all games, visible or not
     */
    List<Game> findAllByOrderByReleaseDateDescIdAsc();

    /**
     * @param slug a URL name
     * @return true when a game already uses it
     */
    boolean existsBySlug(String slug);

    /**
     * @param slug a URL name
     * @param id   the game being edited
     * @return true when another game already uses it
     */
    boolean existsBySlugAndIdNot(String slug, Long id);

    /** @return every game in every status, newest (highest id) first, for administrators */
    List<Game> findAllByOrderByIdDesc();
}
