package com.gameflix.catalog;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

/**
 * One genre, such as "Action", stored as one row of the table {@code genre}.
 *
 * <p>Where it sits: controller → service → repository → <b>database</b>. Games point to their
 * genres through the {@code game_genre} join table (see {@link Game#getGenres()}).
 *
 * <p>Satisfies docs/SPEC.md section 6 (table {@code genre}: id, name unique).
 */
// @Entity: this class maps to a database table. @Table: names it and declares the unique name.
@Entity
@Table(name = "genre", uniqueConstraints = @UniqueConstraint(name = "uk_genre_name", columnNames = "name"))
public class Genre {

    // @Id + @GeneratedValue(IDENTITY): primary key chosen by MySQL's AUTO_INCREMENT.
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    // @Column: column details. The genre's display name, for example "Puzzle".
    @Column(name = "name", nullable = false, length = 50)
    private String name;

    /** Empty constructor that JPA needs to build a Genre when it loads a row. */
    protected Genre() {
    }

    /**
     * Creates a new, not-yet-saved genre.
     *
     * @param name the display name
     */
    public Genre(String name) {
        this.name = name;
    }

    /** @return the database id */
    public Long getId() {
        return id;
    }

    /** @return the display name */
    public String getName() {
        return name;
    }
}
