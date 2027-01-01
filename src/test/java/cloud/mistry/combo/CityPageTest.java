package cloud.mistry.combo;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.http.MediaType;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Deque;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.MatchResult;
import java.util.regex.Pattern;

import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.forwardedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The city page at / and the three.js it imports from the WebJar. Drawing it needs a browser, so that's
 * CityPageIT; this only checks the server side.
 */
// See ComboRestControllerTest for why PIT needs a fresh context.
@DirtiesContext
@WebMvcTest(controllers = ComboRestController.class, properties = "combo.dictionary=words")
class CityPageTest
{
    /** A URL with a scheme, or a protocol-relative one such as //cdn.example.com. */
    private static final Pattern OTHER_HOST = Pattern.compile("https?://|//cdn");

    private static final Pattern IMPORT_MAP = Pattern.compile("(?s)<script type=\"importmap\">(.*?)</script>");
    private static final Pattern MODULE_PRELOAD = Pattern.compile("<link rel=\"modulepreload\" href=\"([^\"]+)\">");
    /** Doc comments in three.js show example imports, which aren't imports. */
    private static final Pattern BLOCK_COMMENT = Pattern.compile("(?s)/\\*.*?\\*/");
    /** import ... from 'x', export ... from 'x' and import 'x'; group 1 is x. */
    private static final Pattern STATIC_IMPORT =
            Pattern.compile("(?m)^(?:(?:import|export)\\b[^;'\"()=]*?\\bfrom\\s*|import\\s*)['\"]([^'\"]+)['\"]");

    @Autowired
    private MockMvc mvc;

    @Test
    void rootForwardsToThePage() throws Exception
    {
        mvc.perform(get("/"))
           .andExpect(status().isOk())
           .andExpect(forwardedUrl("index.html"));
    }

    @Test
    void pageImportsThreeFromTheWebJar() throws Exception
    {
        mvc.perform(get("/index.html"))
           .andExpect(status().isOk())
           .andExpect(content().contentTypeCompatibleWith(MediaType.TEXT_HTML))
           .andExpect(content().string(containsString("\"three\": \"/webjars/three/build/three.module.js\"")))
           .andExpect(content().string(containsString("/city/main.js")));
    }

    /** webjars-locator-lite fills in the version, so the page doesn't change when Dependabot bumps three. */
    @Test
    void threeIsServedWithoutAVersionInThePath() throws Exception
    {
        mvc.perform(get("/webjars/three/build/three.module.js")).andExpect(status().isOk());
        mvc.perform(get("/webjars/three/examples/jsm/controls/MapControls.js")).andExpect(status().isOk());
    }

    /**
     * The page names every module up front, so they download together rather than one import level at a time.
     * If this fails, an import changed (perhaps inside a new three.js): make index.html's modulepreload links match.
     */
    @Test
    void pagePreloadsExactlyTheModulesItImports() throws Exception
    {
        String page = body("/index.html");
        Set<String> preloaded = new TreeSet<>(allOf(MODULE_PRELOAD, page));

        assertEquals(modulesImportedFrom("/city/main.js", importMapOf(page)), preloaded);
        // Some browsers ignore an import map that comes after a module has started to load, and "three" means nothing then.
        assertTrue(page.indexOf("<script type=\"importmap\">") < page.indexOf("<link rel=\"modulepreload\""),
                   "the import map has to come before the preloads");
    }

    /** Every module that {@code main} imports, directly or not, as the paths a browser would request. */
    private Set<String> modulesImportedFrom(String main, JsonNode importMap) throws Exception
    {
        Set<String> found = new TreeSet<>();
        Deque<String> toRead = new ArrayDeque<>(List.of(main));
        while( !toRead.isEmpty() )
        {
            String module = toRead.pop();
            for( String specifier : allOf(STATIC_IMPORT, BLOCK_COMMENT.matcher(body(module)).replaceAll("")) )
            {
                String imported = resolve(specifier, module, importMap);
                if( found.add(imported) ) toRead.push(imported);
            }
        }
        return found;
    }

    private static String resolve(String specifier, String module, JsonNode importMap)
    {
        if( specifier.startsWith(".") || specifier.startsWith("/") ) return URI.create(module).resolve(specifier).toString();
        if( importMap.has(specifier) ) return importMap.get(specifier).asString();
        String prefix = specifier.substring(0, specifier.indexOf('/', specifier.indexOf('/') + 1) + 1);   // three/addons/
        assertTrue(importMap.has(prefix), module + " imports " + specifier + ", which the import map doesn't have");
        return importMap.get(prefix).asString() + specifier.substring(prefix.length());
    }

    private static JsonNode importMapOf(String page)
    {
        return JsonMapper.builder().build().readTree(allOf(IMPORT_MAP, page).getFirst()).get("imports");
    }

    private static List<String> allOf(Pattern pattern, String text)
    {
        return pattern.matcher(text).results().map((MatchResult match) -> match.group(1)).toList();
    }

    private String body(String path) throws Exception
    {
        return mvc.perform(get(path)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
    }

    /** The page must work with only the app reachable: no CDN, no fonts or scripts from anywhere else. */
    @Test
    void pageLoadsNothingFromOtherHosts() throws IOException
    {
        PathMatchingResourcePatternResolver resolver = new PathMatchingResourcePatternResolver();
        List<Resource> files = new ArrayList<>();
        files.add(resolver.getResource("classpath:static/index.html"));
        files.addAll(Arrays.asList(resolver.getResources("classpath:static/city/*.js")));

        assertTrue(files.stream().anyMatch(file -> "main.js".equals(file.getFilename())), "static/city/main.js not found");
        for( Resource file : files )
        {
            String text = file.getContentAsString(StandardCharsets.UTF_8);
            assertFalse(OTHER_HOST.matcher(text).find(), file.getFilename() + " refers to another host");
        }
    }
}
