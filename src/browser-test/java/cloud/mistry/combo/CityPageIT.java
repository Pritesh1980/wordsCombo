package cloud.mistry.combo;

import com.microsoft.playwright.Browser;
import com.microsoft.playwright.BrowserContext;
import com.microsoft.playwright.BrowserType;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.Playwright;
import com.microsoft.playwright.options.ReducedMotion;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.AfterTestExecutionCallback;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.testcontainers.containers.GenericContainer;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * The city page at / in headless Chromium, driven by Playwright. Only in the browser-tests Maven profile
 * (Playwright's driver jar is 220 MB). It runs against either:
 * <ul>
 *   <li>a running app: {@code -Dcombo.url=http://localhost:8080}, the quick loop while working on the page
 *       (run {@code mvn process-resources} after editing static files so the app serves the new ones);</li>
 *   <li>the Docker image, as CI does: {@code -Dcombo.image=combo:local}.</li>
 * </ul>
 * <pre>
 *   mvn -Pbrowser-tests test-compile failsafe:integration-test failsafe:verify -Dit.test=CityPageIT -Dcombo.url=http://localhost:8080
 * </pre>
 * With neither property it's skipped. Chromium has to be installed first (see the pom's browser-tests profile).
 * <p>
 * The page's pure logic lives in small ES modules, which {@link #module} imports into the page and calls, so
 * the JavaScript is unit-tested in a real browser without Node.
 */
class CityPageIT
{
    /** Headless Chromium on a runner without a GPU still needs WebGL 2: SwiftShader renders it in software. */
    private static final List<String> SOFTWARE_WEBGL = List.of(
            "--enable-unsafe-swiftshader", "--use-angle=swiftshader", "--ignore-gpu-blocklist");

    private static String baseUrl;
    private static GenericContainer<?> combo;
    private static Playwright playwright;
    private static Browser browser;

    private BrowserContext context;
    private Page page;
    private boolean opened;

    /** Console errors, uncaught exceptions and failed requests. Any of these fails the test. */
    private final List<String> errors = new ArrayList<>();
    private boolean errorsExpected;

    /**
     * Saves target/city-page-&lt;test&gt;.png when a test fails or logged errors. It runs straight after the
     * test method, before {@link #closeContext} closes the page (a TestWatcher would run too late).
     */
    @RegisterExtension
    final AfterTestExecutionCallback screenshotOnFailure = extension -> {
        boolean failing = extension.getExecutionException().isPresent() || (!errorsExpected && !errors.isEmpty());
        if( failing && page != null && !page.isClosed() )
        {
            page.screenshot(new Page.ScreenshotOptions()
                    .setPath(Path.of("target", "city-page-" + extension.getRequiredTestMethod().getName() + ".png")));
        }
    };

    @BeforeAll
    static void startBrowser()
    {
        baseUrl = System.getProperty("combo.url", "").replaceAll("/+$", "");
        if( baseUrl.isBlank() )
        {
            assumeTrue(!ComboImage.IMAGE.isBlank(),
                       "Set -Dcombo.url=<running app> or -Dcombo.image=<image> to run the browser tests");
            combo = ComboImage.container("city");
            combo.start();
            baseUrl = "http://" + combo.getHost() + ":" + combo.getMappedPort(ComboImage.SERVER_PORT);
        }
        // Chromium is installed by an explicit step (CI, or the command in the pom). Without this,
        // Playwright.create() would also download Firefox and WebKit.
        playwright = Playwright.create(new Playwright.CreateOptions()
                .setEnv(Map.of("PLAYWRIGHT_SKIP_BROWSER_DOWNLOAD", "1")));
        browser = playwright.chromium().launch(new BrowserType.LaunchOptions().setArgs(SOFTWARE_WEBGL));
    }

    @AfterAll
    static void stopBrowser()
    {
        if( browser != null ) browser.close();
        if( playwright != null ) playwright.close();
        if( combo != null ) combo.stop();
    }

    /** By default a test asks for reduced motion, so camera moves cut instead of flying and nothing flashes. */
    @BeforeEach
    void newContext()
    {
        newContext(new Browser.NewContextOptions().setReducedMotion(ReducedMotion.REDUCE));
    }

    @AfterEach
    void closeContext()
    {
        if( context != null ) context.close();
        if( !errorsExpected ) assertEquals(List.of(), errors, "errors in the page");
    }

    /** Replaces this test's browser context with one made with these options, ready to open the page. */
    private void newContext(Browser.NewContextOptions options)
    {
        if( context != null ) context.close();
        errors.clear();
        opened = false;
        context = browser.newContext(options);
        page = context.newPage();
        page.onConsoleMessage(message -> {
            if( "error".equals(message.type()) ) errors.add("console: " + message.text());
        });
        page.onPageError(error -> errors.add("uncaught: " + error));
        page.onRequestFailed(request -> errors.add("request failed: " + request.url() + " " + request.failure()));
        page.onResponse(response -> {
            if( response.status() >= 400 ) errors.add("HTTP " + response.status() + ": " + response.url());
        });
    }

    /** For a test that provokes errors on purpose: they no longer fail it. */
    private void expectErrors()
    {
        errorsExpected = true;
    }

    /** Opens the page at / (once per context). */
    private Page open(String url)
    {
        if( !opened )
        {
            page.navigate(url + "/");
            opened = true;
        }
        return page;
    }

    /**
     * Imports one of the page's modules into the page and evaluates an expression with it bound to {@code m}.
     * The page has to be open: modules that import three.js need its import map.
     */
    private Object module(String path, String expression)
    {
        return open(baseUrl).evaluate("async () => { const m = await import('" + path + "'); return " + expression + "; }");
    }

    // ---- rules.js: the page's word and number rules ----

    @Test
    void numberOfFollowsTheAppsRule()
    {
        assertEquals("813358", module("/city/rules.js", "m.numberOf('HAMMER')"));
        assertEquals("813358", module("/city/rules.js", "m.numberOf('hammer')"));
        assertEquals("012250", module("/city/rules.js", "m.numberOf('TABLET')"));
    }

    @Test
    void parseQueryAcceptsWordsAndNumbers()
    {
        assertEquals("813358", module("/city/rules.js", "m.parseQuery(' hammer ')"));
        assertEquals("000000", module("/city/rules.js", "m.parseQuery('000000')"));
    }

    /** Accented letters, full-width digits, spaces, mixed input, empty, too long: nothing to fly to. */
    @Test
    void parseQueryRejectsEverythingElse()
    {
        assertEquals("[null,null,null,null,null,null,null]", module("/city/rules.js",
                "JSON.stringify(['ÀBCDEF', '１２３４５６', '12 456', 'HAMM3R', '', '1234567', 'HAMMERS'].map(m.parseQuery))"));
    }

    /** Numbers stay strings: 012250 is row 012, so z = 12 - 500, not a number that lost its zero. */
    @Test
    void positionOfUsesRowAndColumn()
    {
        assertEquals("{\"x\":-42,\"z\":-186}", module("/city/rules.js", "JSON.stringify(m.positionOf('314458'))"));
        assertEquals("{\"x\":-250,\"z\":-488}", module("/city/rules.js", "JSON.stringify(m.positionOf('012250'))"));
        assertEquals("{\"x\":-500,\"z\":-500}", module("/city/rules.js", "JSON.stringify(m.positionOf('000000'))"));
        assertEquals("{\"x\":499,\"z\":499}", module("/city/rules.js", "JSON.stringify(m.positionOf('999999'))"));
    }
}
