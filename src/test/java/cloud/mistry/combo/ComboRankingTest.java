package cloud.mistry.combo;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Number lookups put common words first, using the word frequency list. The list only changes the order:
 * without it, lookups return the same words in alphabetical order.
 */
class ComboRankingTest
{
    private static final Path WORDS = Path.of("words");

    @Test
    void ranksByCountThenAlphabeticallyWithUnlistedWordsLast(@TempDir Path dir) throws IOException
    {
        // All four words are 813358. Alphabetical order would be HAMMER, HUMMER, RAMMER, RUMMER.
        Path dictionary = Files.writeString(dir.resolve("words"), "hammer\nhummer\nrammer\nrummer\n");
        Path frequency = Files.writeString(dir.resolve("frequency.txt"), """
                # comments and malformed lines are skipped
                rummer 5
                RAMMER 5
                hummer 9
                hammer lots
                """);

        Combo combo = new Combo(dictionary, frequency.toUri().toURL());

        // HUMMER is most common; RAMMER and RUMMER tie, so alphabetical; HAMMER has no count, so last.
        assertEquals(List.of("HUMMER", "RAMMER", "RUMMER", "HAMMER"), combo.lookupNumber("813358"));
    }

    @Test
    void missingFrequencyListKeepsAlphabeticalOrder()
    {
        Combo combo = new Combo(WORDS, null);

        assertEquals(List.of("RANDEM", "RANDOM"), combo.lookupNumber("814453"));
    }

    @Test
    void unreadableFrequencyListKeepsAlphabeticalOrder(@TempDir Path dir) throws IOException
    {
        URL missing = dir.resolve("no-such-list.txt").toUri().toURL();

        Combo combo = new Combo(WORDS, missing);

        assertEquals(List.of("RANDEM", "RANDOM"), combo.lookupNumber("814453"));
        assertEquals(List.of("DECILE", "DEWILY", "DOCILE", "DOWILY"), combo.lookupNumber("453925"));
    }

    @Test
    void rankingChangesOnlyTheOrder()
    {
        Combo ranked = new Combo(WORDS);
        Combo alphabetical = new Combo(WORDS, null);

        int words = 0;
        for( int n = 0; n < 1_000_000; n++ )
        {
            String number = String.format("%06d", n);
            List<String> rankedWords = new ArrayList<>(ranked.lookupNumber(number));
            List<String> alphabeticalWords = alphabetical.lookupNumber(number);
            rankedWords.sort(null);
            assertEquals(alphabeticalWords, rankedWords, number);
            words += alphabeticalWords.size();
        }
        assertEquals(17462, words, "every dictionary word is returned for exactly one number");
    }
}
