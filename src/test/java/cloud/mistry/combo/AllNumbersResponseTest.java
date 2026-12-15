package cloud.mistry.combo;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.json.JsonMapper;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.zip.GZIPInputStream;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * GET /combo/numbers's response, made once: the JSON, its gzipped copy, and which clients get which, from their
 * Accept-Encoding header (RFC 9110, section 12.5.3).
 */
class AllNumbersResponseTest
{
    private final AllNumbersResponse response = new AllNumbersResponse(
            Map.of("813358", List.of(new RankedWord("HAMMER", 30839))), JsonMapper.builder().build());

    @Test
    void plainCopyIsTheJson()
    {
        assertEquals("{\"813358\":[{\"word\":\"HAMMER\",\"count\":30839}]}",
                new String(response.to(null).getBody(), StandardCharsets.UTF_8));
    }

    @Test
    void gzippedCopyHoldsTheSameJson() throws IOException
    {
        try( GZIPInputStream in = new GZIPInputStream(new ByteArrayInputStream(response.to("gzip").getBody())) )
        {
            assertArrayEquals(response.to(null).getBody(), in.readAllBytes());
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"gzip", "GZIP", "gzip, deflate, br", "br;q=1.0, gzip;q=0.8", " gzip ; q=0.5 ", "x-gzip", "*",
                            "br, *;q=0.5"})
    void gzipGoesTo(String acceptEncoding)
    {
        assertTrue(AllNumbersResponse.acceptsGzip(acceptEncoding), acceptEncoding);
    }

    /** No header, or gzip refused with q=0 (named, or through *, or a q that isn't a number). */
    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", "identity", "br, deflate", "gzip;q=0", "gzip; q=0.000", "*;q=0", "gzip;q=0, *",
                            "gzip;q=often", "gzipped"})
    void plainJsonGoesTo(String acceptEncoding)
    {
        assertFalse(AllNumbersResponse.acceptsGzip(acceptEncoding), String.valueOf(acceptEncoding));
    }
}
