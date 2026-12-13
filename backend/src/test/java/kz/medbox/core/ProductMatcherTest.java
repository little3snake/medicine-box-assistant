package kz.medbox.core;

import kz.medbox.core.Model.ExtractedFields;
import kz.medbox.core.Model.Leaflet;
import kz.medbox.core.Model.MatchResult;
import kz.medbox.core.Model.Variant;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ProductMatcherTest {

    private final ProductMatcher matcher = new ProductMatcher(TestData.catalogue());

    private MatchResult m(String name, String strength, String form, String manufacturer) {
        return matcher.match(new ExtractedFields(name, strength, form, manufacturer));
    }

    @Test
    void exactFieldsGiveConfidentMatch() {
        MatchResult r = m("Парацетамол-Образец", "500 мг", "таблетки", "Образец Фарм");
        assertEquals("para-500", r.candidates().get(0).variantId());
        assertFalse(r.needsClarification(), r.reasons().toString());
    }

    @Test
    void lookAlikeByStrengthIsSeparated() {
        MatchResult r = m("Парацетамол-Образец", "200 мг", "таблетки", "Образец Фарм");
        assertEquals("para-200", r.candidates().get(0).variantId());
        assertFalse(r.needsClarification());
    }

    @Test
    void missingStrengthAsksUser() {
        MatchResult r = m("Парацетамол-Образец", null, "таблетки", "Образец Фарм");
        assertTrue(r.needsClarification());
        assertTrue(r.reasons().contains("STRENGTH_NOT_READ"));
        assertEquals(2, r.candidates().size(), "both strengths should be offered");
    }

    @Test
    void lookAlikeByFormIsSeparated() {
        MatchResult r = m("Ибупрофен-Образец", "100 мг/5 мл", "суспензия", "Образец Фарм");
        assertEquals("ibu-susp", r.candidates().get(0).variantId());
        assertFalse(r.needsClarification());
    }

    @Test
    void ocrTypoStillMatches() {
        MatchResult r = m("Парацетамол-0бразец", "500мг", "таблетки", "Образец Фарм");
        assertEquals("para-500", r.candidates().get(0).variantId());
        assertFalse(r.needsClarification());
    }

    @Test
    void manufacturerOnlyDifferenceIsRankedButConfirmed() {
        // Same name, strength and form; only the manufacturer differs (weight 0.10).
        // The right product is ranked first, but the margin is small, so we ask the user. Safe by design.
        MatchResult r = m("Ибупрофен-Образец", "200 мг", "таблетки", "Другой Завод");
        assertEquals("ibu-200-tab-other", r.candidates().get(0).variantId());
        assertTrue(r.needsClarification());
        assertTrue(r.reasons().contains("AMBIGUOUS"));
    }

    @Test
    void strengthMismatchIsNeverConfident() {
        MatchResult r = m("Парацетамол-Образец", "1000 мг", "таблетки", "Образец Фарм");
        assertTrue(r.needsClarification());
        assertTrue(r.reasons().contains("STRENGTH_MISMATCH"));
    }

    @Test
    void outOfCatalogueProductHasNoCandidates() {
        MatchResult r = m("Аспирин Кардио", "100 мг", "таблетки", "Байер");
        assertTrue(r.candidates().isEmpty());
        assertTrue(r.needsClarification());
        assertTrue(r.reasons().contains("NO_CANDIDATES"));
    }

    @Test
    void emptyPhotoReadingHasNoCandidates() {
        MatchResult r = m(null, null, null, null);
        assertTrue(r.needsClarification());
        assertTrue(r.candidates().isEmpty());
    }

    // --- manufacturer rules (safety: a confident wrong match is the worst error) ---

    @Test
    void sameProductFromAnotherManufacturerIsNeverConfident() {
        // Name, strength and form agree with para-500, but the manufacturer is not in the catalogue.
        // Without a manufacturer check the score is about 0.9 with no close competitor, i.e. a confident wrong leaflet.
        MatchResult r = m("Парацетамол-Образец", "500 мг", "таблетки", "Совсем Другая Компания");
        assertTrue(r.needsClarification());
        assertTrue(r.reasons().contains("MANUFACTURER_MISMATCH"), r.reasons().toString());
    }

    @Test
    void legalFormAndCountryAreIgnoredInManufacturer() {
        MatchResult r = m("Парацетамол-Образец", "500 мг", "таблетки", "ТОО «Образец Фарм», Казахстан");
        assertEquals("para-500", r.candidates().get(0).variantId());
        assertFalse(r.needsClarification(), r.reasons().toString());
    }

    @Test
    void unreadManufacturerDoesNotBlockAMatch() {
        MatchResult r = m("Парацетамол-Образец", "500 мг", "таблетки", null);
        assertFalse(r.needsClarification(), r.reasons().toString());
        assertFalse(r.reasons().contains("MANUFACTURER_MISMATCH"));
    }

    @Test
    void sharedWordsAreCountedAgainstTheShorterName() {
        MatchResult r = m("Парацетамол-Образец", "500 мг", "таблетки", "Образец");
        assertFalse(r.needsClarification(), r.reasons().toString());
    }

    private static ProductMatcher analginMatcher(List<String> aliases) {
        Variant v = new Variant("analgin", "Анальгин", "метамизол натрия", "500 мг", "таблетки",
                "Борисовский завод медицинских препаратов", "РК-ЛС-5№011176", "analgin", false, aliases);
        return new ProductMatcher(new Catalogue(List.of(v), List.<Leaflet>of()));
    }

    @Test
    void brandPrintedOnPackageMatchesThroughAlias() {
        ExtractedFields f = new ExtractedFields("Анальгин", "500 мг", "таблетки", "Borimed");
        MatchResult withAlias = analginMatcher(List.of("Borimed", "Боримед")).match(f);
        assertFalse(withAlias.needsClarification(), withAlias.reasons().toString());
        // Same photo without the alias: safe but asks the user (the first real photo behaved like this).
        MatchResult without = analginMatcher(List.of()).match(f);
        assertTrue(without.needsClarification());
        assertTrue(without.reasons().contains("MANUFACTURER_MISMATCH"));
    }
}
