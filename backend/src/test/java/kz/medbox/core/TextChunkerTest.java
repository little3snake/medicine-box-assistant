package kz.medbox.core;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TextChunkerTest {

    private static String words(String text) {
        return text.strip().replaceAll("\\s+", " ");
    }

    @Test
    void shortTextIsOneChunk() {
        assertEquals(List.of("Принимать внутрь."), TextChunker.split("  Принимать внутрь.  ", 100));
    }

    @Test
    void blankTextHasNoChunks() {
        assertTrue(TextChunker.split("  \n ", 100).isEmpty());
        assertTrue(TextChunker.split(null, 100).isEmpty());
    }

    @Test
    void longTextIsSplitAtSentencesAndNothingIsLost() {
        StringBuilder sb = new StringBuilder();
        for (int i = 1; i <= 60; i++) sb.append("Предложение номер ").append(i).append(" описывает условия применения. ");
        String text = sb.toString();
        List<String> chunks = TextChunker.split(text, 300);

        assertTrue(chunks.size() > 5);
        for (String c : chunks) {
            assertTrue(c.length() <= 300, "chunk too long: " + c.length());
            assertTrue(c.endsWith("."), "chunk must end at a sentence end: " + c);
        }
        assertEquals(words(text), words(String.join(" ", chunks)), "no text may be lost or changed");
    }

    @Test
    void textWithoutSentenceEndsIsCutAtWhitespaceNeverInsideAWord() {
        String text = "слово ".repeat(200).strip();
        List<String> chunks = TextChunker.split(text, 100);
        for (String c : chunks) {
            assertTrue(c.length() <= 100);
            for (String w : c.split(" ")) assertEquals("слово", w);
        }
        assertEquals(words(text), words(String.join(" ", chunks)));
    }

    @Test
    void singleWordLongerThanLimitIsHardCutButKept() {
        String text = "а".repeat(260);
        List<String> chunks = TextChunker.split(text, 100);
        assertEquals(260, String.join("", chunks).length());
        for (String c : chunks) assertTrue(c.length() <= 100);
    }

    @Test
    void tooSmallLimitIsRejected() {
        assertThrows(IllegalArgumentException.class, () -> TextChunker.split("текст", 10));
    }
}
