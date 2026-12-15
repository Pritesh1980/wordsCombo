package cloud.mistry.combo;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.json.JsonCompareMode;
import org.springframework.test.web.servlet.MockMvc;

import java.io.ByteArrayInputStream;
import java.util.zip.GZIPInputStream;

import static org.hamcrest.Matchers.aMapWithSize;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.matchesPattern;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// Uses the dictionary checked into the repo, so results are the same on every machine (CI has no /usr/share/dict/words).
// Throw the Spring context away afterwards. Each test class needs its own context anyway, so this costs
// nothing normally, but PIT (mvn ... pitest-maven:mutationCoverage) runs many code changes in one JVM and
// would otherwise reuse a context built before the change, never seeing changes to bean methods.
@DirtiesContext
@WebMvcTest(controllers = ComboRestController.class, properties = "combo.dictionary=words")
class ComboRestControllerTest
{
    /** What a browser sends: HTML first, anything else as a fallback. */
    private static final String BROWSER_ACCEPT = "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8";

    @Autowired
    private MockMvc mvc;

    @Test
    void healthCheckIsOkWhenDictionaryLoaded() throws Exception
    {
        mvc.perform(get("/combo"))
           .andExpect(status().isOk())
           .andExpect(content().string(containsString("ready")));
    }

    @Test
    void wordLookupReturnsJsonArrayOfDigits() throws Exception
    {
        mvc.perform(get("/combo/words/HAMMER"))
           .andExpect(status().isOk())
           .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
           .andExpect(content().json("[8,1,3,3,5,8]", JsonCompareMode.STRICT));
    }

    @Test
    void numberLookupReturnsMatchingWordsAsJson() throws Exception
    {
        mvc.perform(get("/combo/numbers/813358"))
           .andExpect(status().isOk())
           .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
           .andExpect(content().json("[\"HAMMER\",\"HUMMER\",\"RAMMER\",\"RUMMER\"]", JsonCompareMode.STRICT));
    }

    /** Every number with words, each word with its count, most common first. The page draws its city from this. */
    @Test
    void allNumbersListsRankedWordsWithCounts() throws Exception
    {
        mvc.perform(get("/combo/numbers"))
           .andExpect(status().isOk())
           .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
           .andExpect(jsonPath("$", aMapWithSize(13947)))
           .andExpect(jsonPath("$['813358'][0].word").value("HAMMER"))
           .andExpect(jsonPath("$['813358'][0].count").value(30839))
           .andExpect(jsonPath("$['813358'][3].word").value("RUMMER"));
    }

    /** 651 KB that only changes when the app restarts: a browser keeps its copy and checks it's still current. */
    @Test
    void allNumbersHasAnETagAndIsRevalidated() throws Exception
    {
        mvc.perform(get("/combo/numbers"))
           .andExpect(status().isOk())
           .andExpect(header().string(HttpHeaders.ETAG, matchesPattern("W/\"[0-9a-f]+\"")))
           .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-cache"));
    }

    @Test
    void allNumbersIsNotSentAgainWhenUnchanged() throws Exception
    {
        String etag = mvc.perform(get("/combo/numbers")).andReturn().getResponse().getHeader(HttpHeaders.ETAG);

        mvc.perform(get("/combo/numbers").header(HttpHeaders.IF_NONE_MATCH, etag))
           .andExpect(status().isNotModified())
           .andExpect(content().string(""));
    }

    @Test
    void invalidWordIsRejectedWithProblemDetail() throws Exception
    {
        mvc.perform(get("/combo/words/BOO"))
           .andExpect(status().isBadRequest())
           .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
           .andExpect(jsonPath("$.status").value(400))
           .andExpect(jsonPath("$.title").value("Bad Request"))
           .andExpect(jsonPath("$.detail").value("Word must be exactly 6 letters (A-Z)"));
    }

    @Test
    void invalidNumberIsRejectedWithProblemDetail() throws Exception
    {
        mvc.perform(get("/combo/numbers/12345X"))
           .andExpect(status().isBadRequest())
           .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
           .andExpect(jsonPath("$.status").value(400))
           .andExpect(jsonPath("$.title").value("Bad Request"))
           .andExpect(jsonPath("$.detail").value("Number must be exactly 6 digits"));
    }

    /** An Accept header Spring can't parse must still get the problem body, not an empty 400. */
    @Test
    void malformedAcceptHeaderStillGetsProblemDetail() throws Exception
    {
        mvc.perform(get("/combo/words/BOO").header(HttpHeaders.ACCEPT, "garbage"))
           .andExpect(status().isBadRequest())
           .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
           .andExpect(jsonPath("$.detail").value("Word must be exactly 6 letters (A-Z)"));
    }

    /** The request path holds the input, so this also catches a problem whose {@code instance} is set from it. */
    @Test
    void rejectedInputIsNotEchoedBack() throws Exception
    {
        mvc.perform(get("/combo/words/XYZZY"))
           .andExpect(status().isBadRequest())
           .andExpect(content().string(not(containsString("XYZZY"))));
    }

    @Test
    void rejectedHtmlIsNotEchoedBackToBrowser() throws Exception
    {
        mvc.perform(get("/combo/words/{word}", "<img src=x onerror=alert(1)>")
                .header(HttpHeaders.ACCEPT, BROWSER_ACCEPT))
           .andExpect(status().isBadRequest())
           .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
           // "img" rather than "<img", so a URL-encoded echo (%3Cimg) fails too.
           .andExpect(content().string(not(containsString("img"))));
    }

    /**
     * The 651 KB is gzipped once, when the app starts, rather than on every request: about 45 ms of CPU each,
     * enough for a few clients to keep the server from answering its probes. MockMvc has no Tomcat, so a
     * gzipped body here comes from the app.
     */
    @Test
    void allNumbersIsGzippedByTheApp() throws Exception
    {
        byte[] plain = mvc.perform(get("/combo/numbers")).andReturn().getResponse().getContentAsByteArray();

        byte[] gzipped = mvc.perform(get("/combo/numbers").header(HttpHeaders.ACCEPT_ENCODING, "gzip, deflate, br"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CONTENT_ENCODING, "gzip"))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andReturn().getResponse().getContentAsByteArray();

        try( GZIPInputStream in = new GZIPInputStream(new ByteArrayInputStream(gzipped)) )
        {
            assertArrayEquals(plain, in.readAllBytes());
        }
    }

    /** A cache in between must keep the gzipped and the plain copy apart. */
    @Test
    void allNumbersVariesByAcceptEncoding() throws Exception
    {
        mvc.perform(get("/combo/numbers"))
           .andExpect(status().isOk())
           .andExpect(header().string(HttpHeaders.VARY, containsString(HttpHeaders.ACCEPT_ENCODING)))
           .andExpect(header().doesNotExist(HttpHeaders.CONTENT_ENCODING));
    }
}
