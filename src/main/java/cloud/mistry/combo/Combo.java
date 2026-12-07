package cloud.mistry.combo;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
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

    /** Word counts from English Wikipedia, bundled in the jar. Its header gives the source and licence. */
    private static final String WORD_FREQUENCY = "/word-frequency.txt";
    /** A line of the word frequency list: a 6-letter word, a space, its count. Anything else is skipped. */
    private static final Pattern FREQUENCY_LINE = Pattern.compile("([A-Za-z]{6}) ([0-9]{1,18})");

    /**
     * Every dictionary word, grouped by its number, most common first: "813358" -> [HAMMER, HUMMER, RAMMER, RUMMER].
     * Built once from the same letter-to-digit rule as {@link #lookupWord}, so a number lookup is a
     * single map read and the two directions can't disagree.
     */
    private final Map<String, List<String>> wordsByNumber;

    /**
     * Creates a Combo that loads its words from the given dictionary file (one word per line), and ranks
     * them with the bundled word frequency list.
     *
     * @param dictionary The dictionary file to load.
     */
    public Combo(Path dictionary)
    {
        this(dictionary, Combo.class.getResource(WORD_FREQUENCY));
    }

    /**
     * @param dictionary    The dictionary file to load.
     * @param wordFrequency The word counts that put common words first. When it's null or can't be read, the
     *                      error is logged and number lookups return their words in alphabetical order.
     */
    Combo(Path dictionary, URL wordFrequency)
    {
        wordsByNumber = loadWordsByNumber(dictionary, loadWordFrequency(wordFrequency));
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
     * @return The matching words, most common first (by how often they appear in English Wikipedia), then
     *         alphabetically where counts tie or a word has none; empty if there are none.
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

    /**
     * @return Upper-case word -> count. Empty, with the error logged, when the list is missing or unreadable.
     */
    private static Map<String, Long> loadWordFrequency(URL wordFrequency)
    {
        if( wordFrequency == null )
        {
            logger.error("Unable to find word frequency list [{}]; number lookups will be in alphabetical order",
                         WORD_FREQUENCY);
            return Map.of();
        }

        Map<String, Long> counts = new HashMap<>();
        try( BufferedReader reader = new BufferedReader(
                new InputStreamReader(wordFrequency.openStream(), StandardCharsets.ISO_8859_1)) )
        {
            reader.lines()
                  .map(FREQUENCY_LINE::matcher)
                  .filter(Matcher::matches)
                  .forEach(line -> counts.merge(line.group(1).toUpperCase(Locale.ROOT), Long.parseLong(line.group(2)), Long::sum));
        }
        catch( IOException | UncheckedIOException e )
        {
            logger.error("Unable to read word frequency list [{}]: {}; number lookups will be in alphabetical order",
                         wordFrequency, e.getMessage());
            return Map.of();
        }
        return counts;
    }

    private static Map<String, List<String>> loadWordsByNumber(Path dictionary, Map<String, Long> wordFrequency)
    {
        // Only exact 6-letter words. Cutting longer words down to 6 letters fills the index with
        // fragments such as ARCOGR (from ARCOGRAPH), which then come back as "words".
        // ISO-8859-1 decodes any byte, so one line in another encoding can't fail the whole file; only
        // plain A-Z lines are kept, and those read the same in ISO-8859-1, UTF-8 or ASCII.
        Map<String, Set<String>> grouped = new HashMap<>();
        try( Stream<String> lines = Files.lines(dictionary, StandardCharsets.ISO_8859_1) )
        {
            lines.filter(line -> SIX_LETTERS.matcher(line).matches())
                 .map(line -> line.toUpperCase(Locale.ROOT))
                 .forEach(word -> grouped.computeIfAbsent(numberFor(word), number -> new HashSet<>()).add(word));
        }
        catch( IOException | UncheckedIOException e )
        {
            logger.error("Unable to read words file [{}]: {}", dictionary, e.getMessage());
            return Map.of();
        }

        // Most common first. Equal counts, and words the list doesn't have (count 0), go in alphabetical order.
        Comparator<String> mostCommonFirst = Comparator.comparingLong((String word) -> wordFrequency.getOrDefault(word, 0L))
                                                       .reversed()
                                                       .thenComparing(Comparator.naturalOrder());
        Map<String, List<String>> index = new HashMap<>();
        grouped.forEach((number, words) -> index.put(number, words.stream().sorted(mostCommonFirst).toList()));

        // Lookups log at DEBUG, so in production this line is the sign the dictionary (and ranking) loaded.
        long ranked = grouped.values().stream().flatMap(Set::stream).filter(wordFrequency::containsKey).count();
        logger.info("Loaded {} words under {} numbers from [{}], {} of them ranked by word frequency",
                    grouped.values().stream().mapToInt(Set::size).sum(), index.size(), dictionary, ranked);
        return Map.copyOf(index);
    }
}
