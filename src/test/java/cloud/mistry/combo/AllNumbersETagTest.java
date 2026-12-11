package cloud.mistry.combo;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

/** GET /combo/numbers's ETag stands for its content: a browser revalidating its copy must never keep a different city. */
class AllNumbersETagTest
{
    @TempDir
    private Path dir;

    private String eTagFor(String file, String... words) throws IOException
    {
        Path dictionary = Files.write(dir.resolve(file), List.of(words));
        return new ComboRestController(new Combo(dictionary)).allNumbers().getHeaders().getETag();
    }

    /** Their Map.hashCode()s are equal, as string hash codes often are. */
    @Test
    void differentDictionariesHaveDifferentETags() throws IOException
    {
        assertNotEquals(eTagFor("screed", "SCREED"), eTagFor("screel", "SCREEL"));
    }

    @Test
    void sameDictionaryHasTheSameETag() throws IOException
    {
        assertEquals(eTagFor("first", "HAMMER", "TABLET"), eTagFor("second", "TABLET", "HAMMER"));
    }
}
