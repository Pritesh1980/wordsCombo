package cloud.mistry.combo;

import com.google.common.collect.HashMultimap;
import com.google.common.collect.Multimap;
import com.google.common.collect.Sets;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.*;
import java.util.regex.Pattern;
import java.util.stream.Stream;

public class Combo
{
    private static final Logger logger = LogManager.getLogger(Combo.class.getName());
    private static final Pattern SIX_LETTERS = Pattern.compile("[A-Za-z]{6}");
    private static final Pattern SIX_DIGITS = Pattern.compile("[0-9]{6}");
    private final int CHARS_IN_ALPHABET = 26;
    private static final Path DEFAULT_DICTIONARY = Paths.get("/usr/share/dict/words");
    private static Multimap<Integer,Character> ALPHABET = HashMultimap.create(26,3);
    private final Set<String> sixLetterWords = new HashSet<>(20000);

    /**
     * Creates a Combo that loads its words from {@code /usr/share/dict/words}.
     */
    public Combo()
    {
        this(DEFAULT_DICTIONARY);
    }

    /**
     * Creates a Combo that loads its words from the given dictionary file (one word per line).
     *
     * @param dictionary The dictionary file to load.
     */
    public Combo(Path dictionary)
    {
        initialiseAlphabet();
        initialiseSixLetterWords(dictionary);
        logger.debug("Alphabet: " +ALPHABET);
    }


    /**
     * @return Whether any words were loaded. False when the dictionary file was missing or unreadable,
     *         in which case every number lookup returns no words.
     */
    public boolean hasDictionary()
    {
        return !sixLetterWords.isEmpty();
    }


    /**
     * Takes in a 6 character word and returns the numerical pattern for it.
     *
     * @param word - The word to lookup.
     * @return - The integers that represent the word.
     */
    public ArrayList<Integer> lookupWord(String word)
    {
        // The error message deliberately leaves out the input: callers may send it back to a browser.
        if( word==null || !SIX_LETTERS.matcher(word).matches() )
        {
            throw new IllegalArgumentException("Word must be exactly 6 letters (A-Z)");
        }

        // Locale.ROOT: in a Turkish locale "i" would become the dotted capital "İ", which maps to the wrong digit.
        word = word.toUpperCase(Locale.ROOT);
        logger.info("Analysing: " + word);

        final ArrayList<Integer> numList = new ArrayList<>(6);

        // Convert each char to correct number and add to array to return
        for( int i=0; i<6; i++ )
        {
            numList.add(convertCharToNum(word.charAt(i)));
        }

        return numList;
    }

    /**
     * Converts the char to the ordinal I want.
     *
     * @param ch The character to convert.
     * @return An Integer representation of the character.
     */
    private Integer convertCharToNum(char ch)
    {
        return (ch-64) % 10;
    }


    /**
     * Converts a 6 digit number into potential real words that could be generated from them.
     *
     * @param nums 6 digit number, passed in as a String.
     * @return The potential words that can be generated from the input numbers.
     */
    public List<String> lookupNumber(String nums)
    {
        long startTime = System.nanoTime();

        // ASCII digits only. This check runs before anything is logged, so nothing else can reach the log.
        if( nums==null || !SIX_DIGITS.matcher(nums).matches() )
        {
            throw new IllegalArgumentException("Number must be exactly 6 digits");
        }

        logger.info("Analysing: " + nums);

        HashMap allCombos = new HashMap(6);
        for( int pos=1; pos<7; pos++ )
        {
            int index = Character.digit(nums.charAt(pos-1), 10);
            allCombos.put( pos, ALPHABET.get(index));
        }
        logger.debug( "All combinations of letters = \n" + allCombos );

        Set<List<Character>> retSet = Sets.cartesianProduct(
                (Set<Character>) allCombos.get(1),
                (Set<Character>) allCombos.get(2),
                (Set<Character>) allCombos.get(3),
                (Set<Character>) allCombos.get(4),
                (Set<Character>) allCombos.get(5),
                (Set<Character>) allCombos.get(6)
        );

        //logger.trace(retSet);

        ArrayList<String> retVals = convertCharsToStrings(retSet);
        logger.debug(String.format("%d items in set", retVals.size()));

        // Remove non-words from set
        retVals.retainAll(sixLetterWords);

        logger.debug(String.format("%d items in filtered set", retVals.size()));
        logger.trace(retVals);

        long endTime = System.nanoTime();

        long duration = endTime - startTime;

        logger.info(String.format("Time to lookup %s was %dms", nums, duration/1_000_000));
        logger.info(String.format("%s returned %d results: %s%n", nums, retVals.size(), retVals ));


        return retVals;
    }


    /**
     * Converts a Set of Lists of Characters into an Array of Strings.
     *
     * @param theSet The Set of List of Characters.
     * @return Array of Strings.
     */
    private ArrayList<String> convertCharsToStrings(Set<List<Character>> theSet)
    {
        ArrayList<String> retStrings = new ArrayList<>(theSet.size());

        for( List<Character> charList : theSet )
        {
            StringBuilder sb = new StringBuilder(charList.size());

            for( Character ch : charList )
            {
                sb.append(ch);
            }

            retStrings.add(sb.toString());
        }

        return retStrings;
    }


    /**
     * Initialised a Multivalue hashmap {@link Multimap}. The key is a number between 0-9 and the values are the letters that
     * match such that 1=A, 2=B...10=J, 1=K etc.
     */
    private void initialiseAlphabet()
    {
        Character aChar = 'A';
        int currCount = 1;

        for( int charPosition=1; charPosition!=CHARS_IN_ALPHABET+1; charPosition++, currCount++)
        {
            if( currCount%10 == 0 )
            {
                currCount = 0;
            }

            ALPHABET.put(currCount, aChar);
            aChar++;
        }
    }

    private void initialiseSixLetterWords(Path dictionary)
    {
        // Only exact 6-letter words. Cutting longer words down to 6 letters fills the set with
        // fragments such as ARCOGR (from ARCOGRAPH), which then come back as "words".
        try( Stream<String> lines = Files.lines(dictionary) )
        {
            lines.filter(line -> line.length()==6)
                 .forEach(word -> sixLetterWords.add(word.toUpperCase(Locale.ROOT)));

            logger.debug("Number of 6 letter words = " + sixLetterWords.size());
            logger.trace(sixLetterWords);
        }
        catch (IOException e)
        {
            logger.error("Unable to find words file in [" + dictionary + "]. Exception: " + e.getMessage());
        }
    }
}
