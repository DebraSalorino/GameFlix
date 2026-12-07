package com.gameflix.catalog;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;

/**
 * Reads and writes {@link Genre} rows.
 *
 * <p>Where it sits: {@link GameService} → <b>repository</b> → database; also used by
 * {@link DataSeeder}.
 *
 * <p>Satisfies docs/SPEC.md section 6 ({@code GET /api/v1/genres}: all genre names, A to Z).
 */
public interface GenreRepository extends JpaRepository<Genre, Long> {

    /**
     * All genres in alphabetical order. Spring builds the query from the method name.
     *
     * @return every genre, A to Z
     */
    List<Genre> findAllByOrderByNameAsc();

    /**
     * @param names genre names
     * @return the genres with those names (an unknown name is simply not in the list)
     */
    List<Genre> findByNameIn(Collection<String> names);
}
