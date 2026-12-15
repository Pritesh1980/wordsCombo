package cloud.mistry.combo;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.FileSystemResource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/** The ETags StaticFiles gives static files. StaticFilesTest checks how the app serves them. */
class StaticFileETagsTest
{
    @TempDir
    private Path dir;

    private final StaticFiles.ContentETags eTags = new StaticFiles.ContentETags();

    /** mvn spring-boot:run serves static/ from disk, so an edit must change the ETag without a restart. */
    @Test
    void fileEditedWhileRunningGetsANewETag() throws IOException
    {
        Path file = Files.writeString(dir.resolve("main.js"), "const storeys = 6;");
        String before = eTags.apply(new FileSystemResource(file));

        Files.writeString(file, "const storeys = 12;");

        assertNotEquals(before, eTags.apply(new FileSystemResource(file)));
    }

    /** A file that can't be told apart from others gets no ETag: it's always sent in full, never a wrong 304. */
    @Test
    void fileWithoutALocationHasNoETag()
    {
        assertNull(eTags.apply(new ByteArrayResource(new byte[] {1, 2, 3})));
    }
}
