package cloud.mistry.combo;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeSet;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Converts between 6-letter words and 6-digit numbers, where each letter is its position in the
 * alphabet modulo 10: A=1, B=2 ... J=0, K=1 ... T=0, U=1 ... Z=6.
 */
public class Combo
{
    private static final Logger logger = LogManager.getLogger(Combo.class.getName());
    private static final Pattern SIX_LETTERS = Pattern.compile("[A-Za-z]{6}");
    private static final Pattern SIX_DIGITS = Pattern.compile("[0-9]{6}");

    /**
     * Every dictionary word, grouped by its number: "813358" -> [HAMMER, HUMMER, RAMMER, RUMMER].
     * Built once from the same letter-to-digit rule as {@link #lookupWord}, so a number lookup is a
     * single map read and the two directions can't disagree.
     */
    private final Map<String, List<String>> wordsByNumber;

    /**
     * Creates a Combo that loads its words from the given dictionary file (one word per line).
     *
     * @param dictionary The dictionary file to load.
     */
    public Combo(Path dictionary)
    {
        wordsByNumber = loadWordsByNumber(dictionary);
    }


    /**
     * @return Whether any words were loaded. False when the dictionary file was missing or unreadable,
     *         in which case every number lookup returns no words.
     */
    public boolean hasDictionary()
    {
        return !wordsByNumber.isEmpty();
    }


    /**
     * Takes in a 6 letter word and returns the numerical pattern for it.
     *
     * @param word The word to look up.
     * @return The digit for each letter.
     */
    public List<Integer> lookupWord(String word)
    {
        // The error message deliberately leaves out the input: callers may send it back to a browser.
        if( word==null || !SIX_LETTERS.matcher(word).matches() )
        {
            throw new IllegalArgumentException("Word must be exactly 6 letters (A-Z)");
        }

        // Locale.ROOT: in a Turkish locale "i" would become the dotted capital "İ", which maps to the wrong digit.
        String upperCaseWord = word.toUpperCase(Locale.ROOT);
        logger.debug("Analysing: {}", upperCaseWord);

        List<Integer> digits = new ArrayList<>(6);
        for( char letter : upperCaseWord.toCharArray() )
        {
            digits.add(digitFor(letter));
        }
        return digits;
    }


    /**
     * Converts a 6 digit number into the dictionary words that produce it.
     *
     * @param nums 6 digit number, passed in as a String (it may start with 0).
     * @return The matching words in alphabetical order; empty if there are none.
     */
    public List<String> lookupNumber(String nums)
    {
        // ASCII digits only. This check runs before anything is logged, so nothing else can reach the log.
        if( nums==null || !SIX_DIGITS.matcher(nums).matches() )
        {
            throw new IllegalArgumentException("Number must be exactly 6 digits");
        }

        List<String> words = wordsByNumber.getOrDefault(nums, List.of());
        logger.debug("{} returned {} results: {}", nums, words.size(), words);
        return words;
    }


    /**
     * @param upperCaseLetter A letter from A to Z.
     * @return Its position in the alphabet modulo 10.
     */
    private static int digitFor(char upperCaseLetter)
    {
        return (upperCaseLetter - 'A' + 1) % 10;
    }

    private static String numberFor(String upperCaseWord)
    {
        StringBuilder number = new StringBuilder(upperCaseWord.length());
        for( char letter : upperCaseWord.toCharArray() )
        {
            number.append(digitFor(letter));
        }
        return number.toString();
    }

    private static Map<String, List<String>> loadWordsByNumber(Path dictionary)
    {
        // Only exact 6-letter words. Cutting longer words down to 6 letters fills the index with
        // fragments such as ARCOGR (from ARCOGRAPH), which then come back as "words".
        // ISO-8859-1 decodes any byte, so one line in another encoding can't fail the whole file; only
        // plain A-Z lines are kept, and those read the same in ISO-8859-1, UTF-8 or ASCII.
        Map<String, TreeSet<String>> sorted = new HashMap<>();
        try( Stream<String> lines = Files.lines(dictionary, StandardCharsets.ISO_8859_1) )
        {
            lines.filter(line -> SIX_LETTERS.matcher(line).matches())
                 .map(line -> line.toUpperCase(Locale.ROOT))
                 .forEach(word -> sorted.computeIfAbsent(numberFor(word), number -> new TreeSet<>()).add(word));
        }
        catch( IOException | UncheckedIOException e )
        {
            logger.error("Unable to read words file [{}]: {}", dictionary, e.getMessage());
            return Map.of();
        }

        Map<String, List<String>> index = new HashMap<>();
        sorted.forEach((number, words) -> index.put(number, List.copyOf(words)));
        // Lookups log at DEBUG, so in production this line is the sign the dictionary loaded.
        logger.info("Loaded {} words under {} numbers from [{}]",
                    sorted.values().stream().mapToInt(TreeSet::size).sum(), index.size(), dictionary);
        return Map.copyOf(index);
    }
}
