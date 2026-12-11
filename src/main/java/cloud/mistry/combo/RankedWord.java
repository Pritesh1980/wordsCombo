package cloud.mistry.combo;

/**
 * A dictionary word with its count in English Wikipedia, which is what ranks it among the words for its number.
 *
 * @param word  The word, in upper case.
 * @param count How often it appears in English Wikipedia; 0 when the word frequency list doesn't have it.
 */
public record RankedWord(String word, long count)
{
}
