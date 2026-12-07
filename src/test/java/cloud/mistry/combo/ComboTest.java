package cloud.mistry.combo;

import org.junit.jupiter.api.BeforeEach;

import java.nio.file.Path;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

import static java.util.Arrays.asList;
import static org.junit.jupiter.api.Assertions.*;


public class ComboTest
{
    private static cloud.mistry.combo.Combo combo = null;

    @BeforeEach
    public void setup()
    {
        // Use the dictionary checked into the repo so results don't depend on the build machine.
        combo = new Combo(Path.of("words"));
    }

    @org.junit.jupiter.api.Test
    public void testLookupNullWord()
    {
        Throwable exception = assertThrows(IllegalArgumentException.class,
                ()-> combo.lookupWord(null));
        System.out.println(exception.getMessage());
    }

    @org.junit.jupiter.api.Test
    public void testLookupShortWord()
    {
        Throwable exception = assertThrows(IllegalArgumentException.class,
                ()-> combo.lookupWord("BOO"));
        System.out.println(exception.getMessage());
    }

    @org.junit.jupiter.api.Test
    public void testLookupLongWord()
    {
        Throwable exception = assertThrows(IllegalArgumentException.class,
                ()-> combo.lookupWord("COWABUNGA"), "Wrong exception thrown");
        System.out.println(exception.getMessage());
    }

    @org.junit.jupiter.api.Test
    public void testLookupValidWord01()
    {
       final String word = "AAAAAA";
       Collection<?> ret = combo.lookupWord(word);

        System.out.println(ret);
        assertEquals(6, ret.size(), "Returned number list was of incorrect length.");

        Collection<Integer> expected = asList(1, 1, 1, 1, 1, 1);
        assertEquals(expected, ret, "Returned number array not as expected.");
    }

    @org.junit.jupiter.api.Test
    public void testLookupValidWord02()
    {
        final String word = "HAMMER";
        Collection<?> ret = combo.lookupWord(word);

        System.out.println(ret);
        assertEquals(6, ret.size(), "Returned number list was of incorrect length.");

        Collection<Integer> expected = asList(8, 1, 3, 3, 5, 8);
        assertEquals(expected, ret, "Returned number array not as expected.");
    }

    @org.junit.jupiter.api.Test
    public void testLookupValidWord03()
    {
        final String word = "xxxxxx";
        Collection<?> ret = combo.lookupWord(word);

        System.out.println(ret);
        assertEquals(6, ret.size(), "Returned number list was of incorrect length.");

        Collection<Integer> expected = asList(4, 4, 4, 4, 4, 4);
        assertEquals(expected, ret, "Returned number array not as expected.");
    }

    @org.junit.jupiter.api.Test
    public void testLookupValidWord04()
    {
        final String word = "RANDOM";
        Collection<?> ret = combo.lookupWord(word);

        System.out.println(ret);
        assertEquals(6, ret.size(), "Returned number list was of incorrect length.");

        Collection<Integer> expected = asList(8, 1, 4, 4, 5, 3);
        assertEquals(expected, ret, "Returned number array not as expected.");
    }

    @org.junit.jupiter.api.Test
    public void testLookupWordMapsEveryDigit()
    {
        // Between them these cover all ten digits, including 0 (J, T) and 7 (G, Q).
        assertEquals(asList(0, 5, 2, 9, 1, 2), combo.lookupWord("JOVIAL"));
        assertEquals(asList(6, 9, 7, 6, 1, 7), combo.lookupWord("ZIGZAG"));
        assertEquals(asList(0, 3, 5, 2, 2, 5), combo.lookupWord("TWELVE"));
    }

    @org.junit.jupiter.api.Test
    public void testLookupWordRejectsDigits()
    {
        assertThrows(IllegalArgumentException.class, () -> combo.lookupWord("123456"));
    }

    @org.junit.jupiter.api.Test
    public void testLookupWordRejectsMixedLettersAndDigits()
    {
        assertThrows(IllegalArgumentException.class, () -> combo.lookupWord("HAMM3R"));
    }

    @org.junit.jupiter.api.Test
    public void testLookupWordRejectsNonAsciiLetters()
    {
        assertThrows(IllegalArgumentException.class, () -> combo.lookupWord("hammér"));
    }

    @org.junit.jupiter.api.Test
    public void testLookupWordIgnoresDefaultLocale()
    {
        // In a Turkish locale "i".toUpperCase() is the dotted capital İ, not I.
        Locale original = Locale.getDefault();
        try
        {
            Locale.setDefault(Locale.forLanguageTag("tr-TR"));
            assertEquals(asList(3, 9, 4, 9, 4, 7), combo.lookupWord("mining"));
        }
        finally
        {
            Locale.setDefault(original);
        }
    }

    @org.junit.jupiter.api.Test
    public void testLookupNullNumber()
    {
        Throwable exception = assertThrows(IllegalArgumentException.class,
                ()-> combo.lookupNumber(null), "Wrong exception thrown");
        System.out.println(exception.getMessage());
    }

    @org.junit.jupiter.api.Test
    public void testLookupShortNumber()
    {
        Throwable exception = assertThrows(IllegalArgumentException.class,
                ()-> combo.lookupNumber("BOO"), "Wrong exception thrown");
        System.out.println(exception.getMessage());
    }

    @org.junit.jupiter.api.Test
    public void testLookupLongNumber()
    {
        Throwable exception = assertThrows(IllegalArgumentException.class,
                ()-> combo.lookupNumber("COWABUNGA"), "Wrong exception thrown");
        System.out.println(exception.getMessage());
    }

    @org.junit.jupiter.api.Test
    public void testLookupNonNumber()
    {
        Throwable exception = assertThrows(IllegalArgumentException.class,
                ()-> combo.lookupNumber("12345X"), "Wrong exception thrown");
        System.out.println(exception.getMessage());
    }

    @org.junit.jupiter.api.Test
    public void testLookupNumberRejectsNonAsciiDigits()
    {
        // Arabic-Indic digits 1-6: Character.isDigit() accepts them, but they aren't what the API means by a number.
        assertThrows(IllegalArgumentException.class, () -> combo.lookupNumber("١٢٣٤٥٦"));
    }

    @org.junit.jupiter.api.Test
    public void testLookupNumberWithNoMatches()
    {
        assertEquals(Collections.emptyList(), combo.lookupNumber("123456"));
    }

    @org.junit.jupiter.api.Test
    public void testLookupNumberReturnsOnlyWholeWords()
    {
        // HADDOC, HUDDOC and RUDDOC also fit 814453, but only as the first 6 letters of longer words.
        assertEquals(Arrays.asList("RANDOM", "RANDEM"), combo.lookupNumber("814453"));
    }

    @org.junit.jupiter.api.Test
    public void testLookupNumberPutsCommonWordsFirst()
    {
        // Alphabetical, RANDEM would come first; RANDOM is far more common.
        assertEquals(Arrays.asList("RANDOM", "RANDEM"), combo.lookupNumber("814453"));
        // DEWILY and DOWILY aren't in the frequency list, so they follow, in alphabetical order.
        assertEquals(Arrays.asList("DOCILE", "DECILE", "DEWILY", "DOWILY"), combo.lookupNumber("453925"));
    }

    @org.junit.jupiter.api.Test
    public void testLookupNumberIgnoresPrefixesOfLongerWords()
    {
        // ARCOGR (from ARCOGRAPH) is the only 6-letter prefix that fits 183578.
        assertEquals(Collections.emptyList(), combo.lookupNumber("183578"));
    }

    @org.junit.jupiter.api.Test
    public void testLookupNumberWithLeadingZero()
    {
        assertEquals(Arrays.asList("JOVIAL", "TELIAL"), combo.lookupNumber("052912"));
    }

    @org.junit.jupiter.api.Test
    public void testLookupNumberWithTwoLetterDigits()
    {
        // 7 and 9 each stand for only two letters (G/Q and I/S).
        assertEquals(Arrays.asList("ZIGZAG"), combo.lookupNumber("697617"));
        assertEquals(Arrays.asList("QUIVER"), combo.lookupNumber("719258"));
    }

    @org.junit.jupiter.api.Test
    public void testEveryDictionaryWordIsFoundFromItsOwnNumber() throws java.io.IOException
    {
        // Read the dictionary independently of Combo, then check both directions agree for every word.
        List<String> words = java.nio.file.Files.readAllLines(Path.of("words"), java.nio.charset.StandardCharsets.ISO_8859_1)
                .stream()
                .filter(line -> line.matches("[A-Za-z]{6}"))
                .map(line -> line.toUpperCase(Locale.ROOT))
                .distinct()
                .toList();
        assertEquals(17462, words.size(), "the repo's words file has 17,462 distinct 6-letter words");

        for( String word : words )
        {
            String number = combo.lookupWord(word).stream().map(String::valueOf).collect(java.util.stream.Collectors.joining());
            assertTrue(combo.lookupNumber(number).contains(word), () -> word + " not returned for " + number);
        }
    }

    @org.junit.jupiter.api.Test
    public void testLookupNumberFindsAllMatchingWords()
    {
        assertEquals(Arrays.asList("HAMMER", "HUMMER", "RAMMER", "RUMMER"), combo.lookupNumber("813358"));
    }
}