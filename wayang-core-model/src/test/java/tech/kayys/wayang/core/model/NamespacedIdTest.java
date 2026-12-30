package tech.kayys.wayang.core.model;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class NamespacedIdTest {
    @Test
    void acceptsLegacyManifestIdentifierSyntax() {
        assertEquals("acme.csv-reader", NamespacedId.of("acme.csv-reader").toString());
        assertEquals("acme.csv.reader", NamespacedId.of("acme.csv.reader").toString());
    }

    @Test
    void acceptsExplicitNamespacedIdentifierSyntax() {
        assertEquals("acme:csv.reader", NamespacedId.of("acme:csv.reader").toString());
        assertEquals("acme.tools:csv-reader", NamespacedId.of("acme.tools:csv-reader").toString());
    }

    @Test
    void trimsOnlySurroundingWhitespaceForCompatibility() {
        assertEquals("acme.csv-reader", NamespacedId.of("  acme.csv-reader  ").toString());
    }

    @Test
    void rejectsUppercaseAndWhitespaceWithinIdentifier() {
        assertThrows(IllegalArgumentException.class, () -> NamespacedId.of("Acme:CSV"));
        assertThrows(IllegalArgumentException.class, () -> NamespacedId.of("acme:csv reader"));
        assertThrows(IllegalArgumentException.class, () -> NamespacedId.of("acme.Csv-reader"));
    }

    @Test
    void rejectsMalformedSeparatorsAndEmptySegments() {
        assertAll(
            () -> assertThrows(IllegalArgumentException.class, () -> NamespacedId.of(".acme.csv")),
            () -> assertThrows(IllegalArgumentException.class, () -> NamespacedId.of("acme..csv")),
            () -> assertThrows(IllegalArgumentException.class, () -> NamespacedId.of("acme-")),
            () -> assertThrows(IllegalArgumentException.class, () -> NamespacedId.of("acme:")),
            () -> assertThrows(IllegalArgumentException.class, () -> NamespacedId.of("acme::csv")),
            () -> assertThrows(IllegalArgumentException.class, () -> NamespacedId.of("acme:csv:reader"))
        );
    }

    @Test
    void enforcesMaximumLengthAfterTrimming() {
        String maximumLegacyId = "a." + "b".repeat(253);
        assertEquals(255, NamespacedId.of(maximumLegacyId).value().length());
        assertThrows(IllegalArgumentException.class,
            () -> NamespacedId.of(maximumLegacyId + "b"));
    }

    @Test
    void comparesAndIdentifiesValuesByCanonicalTrimmedText() {
        NamespacedId first = NamespacedId.of("acme.csv-reader");
        NamespacedId same = NamespacedId.of(" acme.csv-reader ");
        NamespacedId later = NamespacedId.of("acme.csv-writer");

        assertEquals(first, same);
        assertEquals(first.hashCode(), same.hashCode());
        assertTrue(first.compareTo(later) < 0);
    }

    @Test
    void rejectsNull() {
        assertThrows(NullPointerException.class, () -> NamespacedId.of(null));
    }
}
