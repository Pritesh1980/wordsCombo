package cloud.mistry.combo;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static java.nio.charset.StandardCharsets.ISO_8859_1;
import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

/**
 * How the dictionary file is read, using small hand-made files. The repo's own words file is sorted,
 * ASCII-only and well-formed, so it can't show what happens with messier input.
 */
class ComboDictionaryTest
{
    @TempDir
    Path dir;

    private Combo comboWith(Charset encoding, String... lines) throws IOException
    {
        Path dictionary = dir.resolve("words");
        Files.write(dictionary, List.of(lines), encoding);
        return new Combo(dictionary);
    }

    @Test
    void resultsAreSortedWhateverOrderTheFileIsIn() throws IOException
    {
        Combo combo = comboWith(UTF_8, "rummer", "hammer", "rammer", "hummer");

        assertEquals(List.of("HAMMER", "HUMMER", "RAMMER", "RUMMER"), combo.lookupNumber("813358"));
    }

    @Test
    void wordsThatDifferOnlyInCaseAreReturnedOnce() throws IOException
    {
        Combo combo = comboWith(UTF_8, "Hammer", "hammer", "HAMMER");

        assertEquals(List.of("HAMMER"), combo.lookupNumber("813358"));
    }

    @Test
    void linesThatAreNotSixPlainLettersAreSkipped() throws IOException
    {
        // Each is 6 characters long, but lookupWord would reject it. "[" would otherwise count as 7,
        // so HAMME[ would come back as a match for 813357.
        Combo combo = comboWith(UTF_8, "hamme[", "o'neil", "ham-er", "hammr1");

        assertFalse(combo.hasDictionary());
    }

    @Test
    void lineThatIsNotUtf8DoesNotLoseTheRestOfTheDictionary() throws IOException
    {
        // In ISO-8859-1, é is the single byte 0xE9, which isn't valid UTF-8 on its own.
        Combo combo = comboWith(ISO_8859_1, "hammer", "résumé");

        assertEquals(List.of("HAMMER"), combo.lookupNumber("813358"));
        // RÉSUMÉ itself isn't indexed: É would count as 7, giving 879137.
        assertEquals(List.of(), combo.lookupNumber("879137"));
    }
}
