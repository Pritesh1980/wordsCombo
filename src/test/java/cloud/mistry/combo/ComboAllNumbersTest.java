package cloud.mistry.combo;

import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Every number that has words, each with its words in lookup order and their English Wikipedia counts. */
class ComboAllNumbersTest
{
    private static final Path WORDS = Path.of("words");

    @Test
    void listsEveryNumberWithWords()
    {
        assertEquals(13_947, new Combo(WORDS).allNumbers().size());
    }

    @Test
    void wordsMatchLookupNumber()
    {
        Combo combo = new Combo(WORDS);

        combo.allNumbers().forEach((number, ranked) ->
                assertEquals(combo.lookupNumber(number), ranked.stream().map(RankedWord::word).toList(), number));
    }

    @Test
    void carriesWikipediaCounts()
    {
        assertEquals(List.of(new RankedWord("HAMMER", 30839), new RankedWord("HUMMER", 1094),
                             new RankedWord("RAMMER", 209), new RankedWord("RUMMER", 45)),
                     new Combo(WORDS).allNumbers().get("813358"));
    }

    @Test
    void unlistedWordsCountZero()
    {
        long unlisted = new Combo(WORDS).allNumbers().values().stream()
                                        .flatMap(List::stream)
                                        .filter(ranked -> ranked.count() == 0)
                                        .count();

        assertEquals(4_808, unlisted);
    }

    @Test
    void numbersAreInOrder()
    {
        List<String> numbers = new ArrayList<>(new Combo(WORDS).allNumbers().keySet());

        assertEquals(numbers.stream().sorted().toList(), numbers);
        assertEquals("010021", numbers.getFirst());
    }

    @Test
    void isUnmodifiable()
    {
        Map<String, List<RankedWord>> numbers = new Combo(WORDS).allNumbers();

        assertThrows(UnsupportedOperationException.class, () -> numbers.put("000000", List.of()));
    }

    /** Without the frequency list nothing is ranked: every count is 0 and the words are alphabetical. */
    @Test
    void withoutFrequencyListCountsAreZeroAndAlphabetical()
    {
        Map<String, List<RankedWord>> numbers = new Combo(WORDS, null).allNumbers();

        assertTrue(numbers.values().stream().flatMap(List::stream).allMatch(ranked -> ranked.count() == 0));
        assertEquals(List.of("HAMMER", "HUMMER", "RAMMER", "RUMMER"),
                     numbers.get("813358").stream().map(RankedWord::word).toList());
    }

    @Test
    void emptyWithoutDictionary()
    {
        assertTrue(new Combo(Path.of("no-such-dictionary")).allNumbers().isEmpty());
    }
}
