package cloud.mistry.combo;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.SerializationFeature;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

/** GET /combo/numbers's ETag stands for its content: a browser revalidating its copy must never keep a different city. */
class AllNumbersETagTest
{
    private static final JsonMapper JSON = JsonMapper.builder().build();

    @TempDir
    private Path dir;

    private Combo comboOf(String file, String... words) throws IOException
    {
        return new Combo(Files.write(dir.resolve(file), List.of(words)));
    }

    private static String eTagOf(Combo combo, JsonMapper json)
    {
        return new ComboRestController(combo, json).allNumbers(null).getHeaders().getETag();
    }

    /** Their Map.hashCode()s are equal, as string hash codes often are. */
    @Test
    void differentDictionariesHaveDifferentETags() throws IOException
    {
        assertNotEquals(eTagOf(comboOf("screed", "SCREED"), JSON), eTagOf(comboOf("screel", "SCREEL"), JSON));
    }

    @Test
    void sameDictionaryHasTheSameETag() throws IOException
    {
        assertEquals(eTagOf(comboOf("first", "HAMMER", "TABLET"), JSON), eTagOf(comboOf("second", "TABLET", "HAMMER"), JSON));
    }

    /**
     * The same dictionary written differently, as after a Jackson upgrade or a new field: a browser holding the
     * old JSON must get the new one, or the page would read a shape it no longer expects.
     */
    @Test
    void differentJsonForTheSameDictionaryHasADifferentETag() throws IOException
    {
        Combo combo = comboOf("hammer", "HAMMER");
        JsonMapper indented = JsonMapper.builder().enable(SerializationFeature.INDENT_OUTPUT).build();

        assertNotEquals(eTagOf(combo, JSON), eTagOf(combo, indented));
    }
}
