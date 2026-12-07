package com.gameflix.subscription;

import jakarta.persistence.Column;
import jakarta.persistence.Id;
import org.junit.jupiter.api.Test;
import org.springframework.data.repository.CrudRepository;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Set;
import java.util.TreeSet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Proves the audit log is append-only in code (run 03-audit-and-correlation, AC-3; SPEC-R2
 * section 3.2: "the repository interface declares no update or delete method, and every column is
 * updatable = false").
 *
 * <p>Where it sits: plain JUnit with Java reflection only; no Spring, no database. It reads the
 * shape of {@link AuditLogRepository} and {@link AuditLogEntry} as compiled.
 */
class AuditLogRepositoryTest {

    /**
     * Rule AC-3: the repository is not a CrudRepository (which would bring deleteById and friends).
     * Sends: nothing; inspects the type.
     * Expects: an interface that CrudRepository is not assignable from.
     */
    @Test
    void repository_isNotACrudRepository() {
        assertTrue(AuditLogRepository.class.isInterface());
        assertFalse(CrudRepository.class.isAssignableFrom(AuditLogRepository.class));
    }

    /**
     * Rule AC-3: no declared or inherited method can update or delete a row.
     * Sends: nothing; lists every public method of the interface.
     * Expects: no name starting with delete, update or remove, and only save and the page query.
     */
    @Test
    void repository_hasNoUpdateOrDeleteMethod() {
        Set<String> names = new TreeSet<>();
        for (Method method : AuditLogRepository.class.getMethods()) {
            String name = method.getName();
            assertFalse(name.startsWith("delete"), "unexpected method " + name);
            assertFalse(name.startsWith("update"), "unexpected method " + name);
            assertFalse(name.startsWith("remove"), "unexpected method " + name);
            names.add(name);
        }

        assertEquals(Set.of("findAllByOrderByOccurredAtDescIdDesc", "save"), names);
    }

    /**
     * Rule AC-3: once written, no column of a row can be changed by JPA.
     * Sends: nothing; reads the annotations on every persistent field of AuditLogEntry.
     * Expects: every non-id field has @Column(updatable = false), and so does the id if it
     * carries @Column at all.
     */
    @Test
    void entry_everyColumnIsNotUpdatable() {
        int columnCount = 0;
        for (Field field : AuditLogEntry.class.getDeclaredFields()) {
            // Static fields (constants) are not columns.
            if (Modifier.isStatic(field.getModifiers())) {
                continue;
            }
            Column column = field.getAnnotation(Column.class);
            boolean isId = field.isAnnotationPresent(Id.class);

            // A data field without @Column would be updatable by default, so it must have one.
            if (!isId) {
                assertNotNull(column, "field " + field.getName() + " needs @Column(updatable = false)");
            }
            if (column != null) {
                assertFalse(column.updatable(), "field " + field.getName() + " is updatable");
                columnCount = columnCount + 1;
            }
        }

        // The eleven data columns of SPEC-R2 section 3.2 (id may or may not carry @Column).
        assertTrue(columnCount >= 11, "expected at least 11 @Column fields, found " + columnCount);
    }
}
