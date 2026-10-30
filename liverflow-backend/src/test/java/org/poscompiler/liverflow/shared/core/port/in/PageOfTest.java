package org.poscompiler.liverflow.shared.core.port.in;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;

/**
 * Pure unit coverage of the {@link PageOf} record's compact-constructor invariants.
 * No Spring context; no framework imports beyond JUnit.
 */
class PageOfTest {

    @Test
    void rejectsNegativeTotalCount() {
        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> new PageOf<>(List.of(), -1L, 0, 1));
        assertTrue(ex.getMessage().contains("totalCount"), ex.getMessage());
    }

    @Test
    void rejectsNegativePage() {
        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> new PageOf<>(List.of(), 0L, -1, 1));
        assertTrue(ex.getMessage().contains("page"), ex.getMessage());
    }

    @Test
    void rejectsZeroPageSize() {
        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> new PageOf<>(List.of(), 0L, 0, 0));
        assertTrue(ex.getMessage().contains("pageSize"), ex.getMessage());
    }

    @Test
    void rejectsNegativePageSize() {
        assertThrows(IllegalArgumentException.class,
                () -> new PageOf<>(List.of(), 0L, 0, -5));
    }

    @Test
    void normalizesNullItemsToEmptyList() {
        PageOf<String> page = new PageOf<>(null, 0L, 0, 1);
        assertNotNull(page.items(), "null items must be normalised to a non-null list");
        assertTrue(page.items().isEmpty());
    }

    @Test
    void preservesItemsOrdering() {
        List<String> original = List.of("a", "b", "c");
        PageOf<String> page = new PageOf<>(original, 3L, 0, 10);
        assertEquals(List.of("a", "b", "c"), page.items());
        assertEquals(3L, page.totalCount());
    }
}
