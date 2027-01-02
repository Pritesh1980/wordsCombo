package cloud.mistry.combo;

import com.microsoft.playwright.Browser;
import com.microsoft.playwright.BrowserContext;
import com.microsoft.playwright.BrowserType;
import com.microsoft.playwright.Mouse;
import com.microsoft.playwright.CDPSession;
import com.microsoft.playwright.ElementHandle;
import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.Playwright;
import com.microsoft.playwright.Route;
import com.microsoft.playwright.TimeoutError;
import com.microsoft.playwright.options.AriaRole;
import com.microsoft.playwright.options.BoundingBox;
import com.microsoft.playwright.options.ReducedMotion;
import com.microsoft.playwright.options.WaitUntilState;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.AfterTestExecutionCallback;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.testcontainers.containers.GenericContainer;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.URI;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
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
        return open(url, WaitUntilState.LOAD);
    }

    /**
     * Opens the page at / (once per context), waiting only until {@code state}. A test that holds back a script needs
     * an earlier one than LOAD, which waits for the page's scripts.
     */
    private Page open(String url, WaitUntilState state)
    {
        if( !opened )
        {
            page.navigate(url + "/", new Page.NavigateOptions().setWaitUntil(state));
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

    /** Opens the page and waits until it has drawn the whole city. */
    private Page openCity()
    {
        open(baseUrl);
        page.waitForSelector("body[data-state='ready'][data-buildings]");
        return page;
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

    // ---- The city: data.js, and the page drawing it ----

    /** Common words glow, words the frequency list doesn't have are barely lit (14). */
    @Test
    void brightnessUsesALogScale()
    {
        assertEquals("[14,20,53,185,255]",
                     module("/city/data.js", "JSON.stringify([0, 1, 45, 30839, 3511037].map(m.brightness))"));
    }

    @Test
    void parseCityKeepsOrderAndStrings()
    {
        assertEquals("{\"numbers\":[\"012250\",\"813358\"],\"index\":0,\"words\":[[\"TALBOT\"],[\"HAMMER\"]]}",
                     module("/city/data.js", """
                             (() => {
                               const city = m.parseCity({"813358": [{word: "HAMMER", count: 30839}],
                                                         "012250": [{word: "TALBOT", count: 5}]});
                               return JSON.stringify({numbers: city.numbers, index: city.indexOf.get("012250"),
                                                      words: city.words});
                             })()"""));
    }

    @Test
    void pageRendersTheCity()
    {
        openCity();

        assertEquals("13947", page.getAttribute("body", "data-buildings"));
        assertEquals(true, page.evaluate("() => !!document.querySelector('canvas').getContext('webgl2')"));
    }

    /**
     * The dictionary and every module are requested as soon as the page arrives, not once the modules that want them
     * have run, and each only once.
     */
    @Test
    void everythingIsRequestedUpFront()
    {
        List<String> requested = new ArrayList<>();
        page.onRequest(request -> requested.add(URI.create(request.url()).getPath()));
        AtomicReference<Route> main = new AtomicReference<>();
        page.route("**/city/main.js", main::set);
        open(baseUrl, WaitUntilState.COMMIT);
        // With main.js held back, nothing has been imported yet. The browser reads ahead, so it may ask for main.js
        // before the page's own script asks for the dictionary; if the dictionary waited for main.js, this would time out.
        page.waitForCondition(() -> main.get() != null && requested.contains("/combo/numbers"));
        List<String> upFront = List.copyOf(requested);

        main.get().resume();
        openCity();
        assertEquals(upFront, requested, "requested late, or twice");
    }

    /**
     * The city is drawn into the bloom's own buffers, and only a finished picture reaches the canvas. Multisampling
     * the canvas would cost memory and time and smooth nothing.
     */
    @Test
    void canvasIsNotMultisampled()
    {
        openCity();
        assertEquals(false, page.evaluate("() => document.querySelector('#city canvas').getContext('webgl2').getContextAttributes().antialias"));
    }

    /** With reduced motion the page cuts straight to a close-up, which has lit windows and roofs. */
    @Test
    void canvasIsNotBlank() throws IOException
    {
        openCity();
        BufferedImage image = ImageIO.read(new ByteArrayInputStream(page.locator("canvas").screenshot()));

        long lit = 0;
        for( int y = 0; y < image.getHeight(); y++ )
        {
            for( int x = 0; x < image.getWidth(); x++ )
            {
                int rgb = image.getRGB(x, y);
                if( Math.max(rgb >> 16 & 0xff, Math.max(rgb >> 8 & 0xff, rgb & 0xff)) >= 60 ) lit++;
            }
        }
        double share = (double) lit / ((long) image.getWidth() * image.getHeight());
        assertTrue(share >= 0.02, "only " + share * 100 + "% of the canvas is lit");
    }

    /** A network error or a 500 says so, rather than leaving a blank or half-built page. */
    @Test
    void failedDataRequestShowsAnError()
    {
        expectErrors();
        page.route("**/combo/numbers", Route::abort);
        assertShowsLoadError();

        newContext();
        page.route("**/combo/numbers", route -> route.fulfill(new Route.FulfillOptions().setStatus(500)));
        assertShowsLoadError();
    }

    private void assertShowsLoadError()
    {
        open(baseUrl);
        page.waitForSelector("body[data-state='error']");
        String status = page.textContent("#status");
        assertTrue(status.startsWith("Couldn't load the city"), status);
        assertFalse(page.isVisible("#bar"), "controls shown with no city to use them on");
        assertFalse(page.isVisible("#hint"), "hint shown with no city to use it on");
    }

    /** The controls come with the city: before it's drawn they'd do nothing. */
    @Test
    void controlsWaitForTheCity()
    {
        AtomicReference<Route> held = new AtomicReference<>();
        page.route("**/combo/numbers", held::set);
        open(baseUrl);
        page.waitForCondition(() -> held.get() != null);
        assertFalse(page.isVisible("#bar"), "controls shown while loading");
        assertFalse(page.isVisible("#hint"), "hint shown while loading");

        held.get().resume();
        openCity();
        assertTrue(page.isVisible("#bar"));
        assertTrue(page.isVisible("#hint"));
    }

    /** The app starts without a dictionary and GET /combo/numbers is {}: an empty city, with a reason. */
    @Test
    void noDictionaryShowsAMessage()
    {
        assumeTrue(!ComboImage.IMAGE.isBlank(), "needs -Dcombo.image to start a second container");
        try( GenericContainer<?> empty = ComboImage.container("city-no-dictionary").withEnv("COMBO_DICTIONARY", "/nonexistent") )
        {
            empty.start();
            open("http://" + empty.getHost() + ":" + empty.getMappedPort(ComboImage.SERVER_PORT));
            page.waitForSelector("body[data-state='no-dictionary']");
            assertEquals("The server has no dictionary loaded, so the city is empty.", page.textContent("#status"));
        }
    }

    // ---- Search, the card and the phone layout ----

    private void search(String text)
    {
        page.fill("#q", text);
        page.press("#q", "Enter");
    }

    /** The number on the card, or "" when the card is empty. */
    private String cardNumber()
    {
        return (String) page.evaluate("() => document.querySelector('#card .num')?.textContent ?? ''");
    }

    /** The card's storeys, top first, without the "street level" label. */
    private String storeys()
    {
        return (String) page.evaluate(
                "() => JSON.stringify([...document.querySelectorAll('#card li')].map(li => li.firstChild.textContent.trim()))");
    }

    @Test
    void searchingAWordShowsItsNumberAndStoreys()
    {
        openCity();
        search("HAMMER");

        assertEquals("813358", page.textContent("#card .num"));
        assertEquals("[\"RUMMER\",\"RAMMER\",\"HUMMER\",\"HAMMER\"]", storeys());
        assertTrue(page.textContent("#card li:last-child").contains("street level, most common"));
    }

    /** TABLET is 012250: the leading zero is part of the number, on the card as everywhere. */
    @Test
    void leadingZeroSurvives()
    {
        openCity();
        search("TABLET");

        assertEquals("012250", page.textContent("#card .num"));
        assertEquals("[\"TUBLET\",\"TALLET\",\"TABLET\",\"TALBOT\"]", storeys());
    }

    @Test
    void numberWithoutWordsIsAnEmptyLot()
    {
        openCity();
        search("000000");

        assertEquals("000000", page.textContent("#card .num"));
        assertTrue(page.textContent("#card").contains("an empty lot"));
    }

    /** A pasted word can bring spaces with it, which the search trims rather than counting against six letters. */
    @Test
    void pastedSearchIsTrimmed()
    {
        openCity();
        page.focus("#q");
        page.keyboard().insertText(" hammer ");
        page.press("#q", "Enter");

        assertEquals("813358", page.textContent("#card .num"));
    }

    /** The page waits 1.4 s before flying in; whatever the visitor picks first is where they wanted to go. */
    @Test
    void firstChoiceBeatsTheOpeningFlight()
    {
        newContext(new Browser.NewContextOptions().setReducedMotion(ReducedMotion.NO_PREFERENCE));
        open(baseUrl);
        page.waitForSelector("body[data-state='ready']");
        search("HAMMER");
        page.waitForTimeout(2500);
        assertEquals("813358", page.textContent("#card .num"), "a search");

        newContext(new Browser.NewContextOptions().setReducedMotion(ReducedMotion.NO_PREFERENCE));
        open(baseUrl);
        page.waitForSelector("body[data-state='ready']");
        page.mouse().click(640, 360);   // whatever is at the middle of the city, or nothing
        String picked = cardNumber();
        page.waitForTimeout(2500);
        assertEquals(picked, cardNumber(), "a click");
    }

    /** A dictionary without MANNER (314458) still opens on a tower: the tallest it has. */
    @Test
    void openingFindsATowerInAnyDictionary()
    {
        page.route("**/combo/numbers", route -> route.fulfill(new Route.FulfillOptions().setContentType("application/json")
                .setBody("{\"813358\":[{\"word\":\"HAMMER\",\"count\":30839}],"
                         + "\"012250\":[{\"word\":\"TABLET\",\"count\":7},{\"word\":\"TALBOT\",\"count\":5}]}")));
        openCity();

        assertEquals("012250", cardNumber());
    }

    /** A drag that wanders off and comes back near where it started is still a drag, not a click. */
    @Test
    void dragThatComesBackIsNotAClick()
    {
        openCity();
        search("000000");   // an empty lot: a click near here would clear the card
        page.mouse().move(640, 400);
        page.mouse().down();
        page.mouse().move(900, 400, new Mouse.MoveOptions().setSteps(5));
        page.mouse().move(642, 401, new Mouse.MoveOptions().setSteps(5));
        page.mouse().up();

        assertEquals("000000", cardNumber());
    }

    /** Someone who turns on reduced motion with the page open gets it at once: searches cut, nothing flashes. */
    @Test
    void reducedMotionAppliesWithoutAReload()
    {
        newContext(new Browser.NewContextOptions().setReducedMotion(ReducedMotion.NO_PREFERENCE));
        openCity();
        page.emulateMedia(new Page.EmulateMediaOptions().setReducedMotion(ReducedMotion.REDUCE));

        search("HAMMER");
        page.evaluate("async () => { for (let i = 0; i < 2; i++) await new Promise(requestAnimationFrame); }");
        // Right after the search the camera is already at HAMMER's door: the middle of the screen shows it or a
        // neighbour (814358 stands just in front), not the city from 1,000 units up.
        Object near = page.evaluate("() => { const n = window.city.pick(640, 400);"
                                    + " return n === null ? null : Math.hypot(+n.slice(3) - 358, +n.slice(0, 3) - 813); }");
        assertTrue(near instanceof Number d && d.doubleValue() <= 3, "a search cuts to its building, but the middle shows " + near);

        Sampled sampled = strikeAndSample("[[0, '314425']]", 0.6);
        assertEquals(0, sampled.flashes(), "flashes after turning on reduced motion");
    }

    /**
     * From the street the fog hides the far city completely, so the pointer can't find buildings there either:
     * hovering or clicking what looks like empty sky names nothing.
     */
    @Test
    void pointerFindsNothingHiddenByFog()
    {
        openCity();   // reduced motion: a cut to the close-up of 314458 (x -42, z -186)
        String furthest = (String) page.evaluate("""
                () => {
                  let furthest = { distance: 0, number: null };
                  for (let y = 0; y <= innerHeight / 2; y += 25) {
                    for (let x = 0; x <= innerWidth; x += 80) {
                      const number = window.city.pick(x, y);
                      if (number === null) continue;
                      const distance = Math.hypot(+number.slice(3) - 500 + 42, +number.slice(0, 3) - 500 + 186);
                      if (distance > furthest.distance) furthest = { distance: Math.round(distance), number };
                    }
                  }
                  return JSON.stringify(furthest);
                }""");
        int distance = Integer.parseInt(furthest.replaceAll(".*\"distance\":(\\d+).*", "$1"));
        assertTrue(distance < 160, "picked a building hidden by fog: " + furthest);
    }

    /** Nothing to fly to: the card keeps what it showed, and nothing errors (checked after each test). */
    @Test
    void junkSearchKeepsTheCard()
    {
        openCity();
        search("HAMMER");
        search("HAMM3R");

        assertEquals("813358", page.textContent("#card .num"));
    }

    /** A mouse gets a tooltip, which goes when the camera leaves rather than naming a building no longer there. */
    @Test
    void tooltipDoesNotOutstayTheCamera()
    {
        openCity();
        page.mouse().move(640, 400);   // the opening close-up has MANNER's tower in the middle
        page.waitForSelector("#tip:has-text('314458 MANNER')");

        search("000000");
        page.waitForFunction("() => getComputedStyle(document.getElementById('tip')).display === 'none'"
                             + " || !document.getElementById('tip').textContent.startsWith('314458')");
    }

    @Test
    void phoneLayoutLoadsCleanly()
    {
        newContext(new Browser.NewContextOptions().setReducedMotion(ReducedMotion.REDUCE)
                           .setViewportSize(390, 844).setIsMobile(true).setHasTouch(true));
        openCity();

        assertFalse(page.isVisible("#hint"));
        BoundingBox bar = page.locator("#bar").boundingBox();
        assertTrue(bar.x >= 0 && bar.x + bar.width <= 390 && bar.y >= 0 && bar.y + bar.height <= 844,
                   "#bar is outside the viewport: " + bar.x + "," + bar.y + " " + bar.width + "x" + bar.height);
    }

    // ---- Accessibility: what screen readers hear, and contrast ----

    /**
     * Keeps what a screen reader would read out: text that arrives in a live region, as {@code window.spoken[id]}.
     * It starts once the HTML is parsed but before main.js runs.
     */
    private static final String SCREEN_READER = """
            window.spoken = {};
            const listen = () => new MutationObserver(changes => {
              for (const { target, addedNodes } of changes) {
                const region = (target.closest ? target : target.parentElement).closest('[aria-live], [role=alert], [role=status]');
                if (!region || region.getAttribute('aria-live') === 'off') continue;
                for (const node of addedNodes) (window.spoken[region.id] ??= []).push(node.textContent);
              }
            }).observe(document.body, { childList: true, subtree: true });
            document.addEventListener('readystatechange', listen, { once: true });
            """;

    /** What a screen reader has read out from a region so far, or "" for nothing. */
    private String spoken(String id)
    {
        return (String) page.evaluate("id => (window.spoken[id] ?? []).join(' | ')", id);
    }

    /** Nobody asked for the opening's building, so it isn't read out. The ones they search for or click are. */
    @Test
    void onlyChosenBuildingsAreReadOut()
    {
        for( ReducedMotion motion : List.of(ReducedMotion.REDUCE, ReducedMotion.NO_PREFERENCE) )
        {
            newContext(new Browser.NewContextOptions().setReducedMotion(motion));
            page.addInitScript(SCREEN_READER);
            openCity();
            page.waitForSelector("#card .num");   // the opening's building, after 1.4 s unless motion is reduced
            assertEquals("", spoken("card"), "the opening, " + motion);

            search("HAMMER");
            String heard = spoken("card");
            assertTrue(heard.startsWith("813358 |") && heard.contains("HUMMER"), "a search, " + motion + ": " + heard);
        }

        newContext();
        page.addInitScript(SCREEN_READER);
        openCity();
        page.mouse().click(640, 400);   // MANNER's tower, in the middle of the opening close-up
        String heard = spoken("card");
        assertTrue(heard.startsWith("314458 |"), "a click: " + heard);
    }

    private static final String SEARCH_PROBLEM = "Search needs 6 letters (A to Z) or 6 digits.";

    /** A search that can't work says why, on the page and to screen readers, each time it's tried. */
    @Test
    void failedSearchSaysWhy()
    {
        page.addInitScript(SCREEN_READER);
        openCity();
        Locator q = page.locator("#q"), problem = page.locator("#problem");
        assertThat(problem).isHidden();
        assertThat(q).hasAccessibleDescription("");
        double button = page.locator("#rain").boundingBox().x;

        search("HAMM3R");
        assertThat(problem).isVisible();
        assertThat(problem).hasRole(AriaRole.ALERT);
        assertThat(q).hasAttribute("aria-invalid", "true");
        assertThat(q).hasAccessibleDescription(SEARCH_PROBLEM);
        assertEquals(SEARCH_PROBLEM, spoken("problem"));
        assertEquals(button, page.locator("#rain").boundingBox().x, "the message moved the buttons");

        page.press("#q", "Enter");
        assertEquals(SEARCH_PROBLEM + " | " + SEARCH_PROBLEM, spoken("problem"), "a second try");
    }

    /** The message goes as soon as they start to fix it, and when a search works. */
    @Test
    void searchProblemClears()
    {
        openCity();
        search("HAMM3R");
        page.keyboard().type("H");   // the failed search is selected, so this replaces it
        assertEquals("H", page.inputValue("#q"));
        assertNoSearchProblem("typing");

        search("");
        assertThat(page.locator("#problem")).isVisible();
        page.evaluate("() => { document.getElementById('q').value = 'HAMMER'; }");   // no input event
        page.press("#q", "Enter");
        assertEquals("813358", cardNumber());
        assertNoSearchProblem("a search that works");
    }

    private void assertNoSearchProblem(String after)
    {
        assertEquals("", page.textContent("#problem"), after);
        assertFalse(page.isVisible("#problem"), after);
        assertEquals("false", page.getAttribute("#q", "aria-invalid"), after);
    }

    @Test
    void searchProblemFitsOnAPhone()
    {
        newContext(new Browser.NewContextOptions().setReducedMotion(ReducedMotion.REDUCE)
                           .setViewportSize(320, 568).setIsMobile(true).setHasTouch(true));
        openCity();
        search("HAMM3R");

        BoundingBox problem = page.locator("#problem").boundingBox(), bar = page.locator("#bar").boundingBox();
        assertTrue(problem.x >= 0 && problem.x + problem.width <= 320, "off the side: " + problem.x + " + " + problem.width);
        assertTrue(problem.y >= 0 && problem.y + problem.height <= bar.y, "it covers the controls");
    }

    /**
     * WCAG 1.4.3: text has 4.5:1 contrast, or 3:1 if it's large, whatever is behind it. Most of the text is drawn over
     * the city, and the visitor can move a lit window under any of it.
     */
    @Test
    void textStandsOutFromTheCity() throws IOException
    {
        openCity();
        assertReadable("the opening and the hint");
        // Not real rain: in software it keeps the GPU so busy that screenshots time out.
        page.evaluate("() => { document.getElementById('rainStats').textContent = '400 lookups · 6 found words (1.5%)'; }");
        assertReadable("the rain's stats");
        search("HAMM3R");
        assertReadable("a failed search");
        search("999999");
        assertReadable("an empty lot");

        newContext(new Browser.NewContextOptions().setReducedMotion(ReducedMotion.REDUCE)
                           .setViewportSize(390, 844).setIsMobile(true).setHasTouch(true));
        openCity();
        assertReadable("a phone");
    }

    /** Every line of text on the page: its colour, the contrast it needs and where it is. */
    private static final String LINES = """
            () => {
              const lines = [];
              const add = (text, style, { x, y, width, height }) => {
                if (!width || !height) return;
                const [r, g, b] = style.color.match(/[\\d.]+/g).map(Number);
                lines.push({ text, r, g, b, needs: parseFloat(style.fontSize) >= 24 ? 3 : 4.5, x, y, width, height });
              };
              const texts = document.createTreeWalker(document.body, NodeFilter.SHOW_TEXT);
              while (texts.nextNode()) {
                const range = document.createRange();
                range.selectNodeContents(texts.currentNode);
                const text = texts.currentNode.textContent.trim();
                if (text) for (const box of range.getClientRects()) add(text, getComputedStyle(texts.currentNode.parentElement), box);
              }
              const q = document.getElementById('q');
              if (!q.value) add(q.placeholder, getComputedStyle(q, '::placeholder'), q.getBoundingClientRect());
              return lines;
            }""";

    /**
     * Checks the text over the city as it is, and over plain white. White is the worst there can be behind the text's
     * dark backing. Without a backing it isn't: grey text stands out from white, but not from an orange window.
     */
    private void assertReadable(String view) throws IOException
    {
        page.evaluate("() => document.activeElement.blur()");   // no blinking caret between two screenshots
        assertEquals(List.of(), faintLines(), view + ": too faint over the city");
        ElementHandle white = page.addStyleTag(new Page.AddStyleTagOptions()
                .setContent("#city { background: white; } canvas { visibility: hidden; }"));
        assertEquals(List.of(), faintLines(), view + ": too faint over white");
        white.evaluate("style => style.remove()");
    }

    /**
     * The lines of text with too little contrast. Each line's colour is compared with the pixels its letters cover and
     * touch, taken from a screenshot with the text hidden. 95% of them have to pass, since the tips of the card's number
     * stick out of its box.
     */
    @SuppressWarnings("unchecked")
    private List<String> faintLines() throws IOException
    {
        List<Map<String, Object>> lines = (List<Map<String, Object>>) page.evaluate(LINES);
        assertFalse(lines.isEmpty(), "no text");
        BufferedImage shown = screenshot();
        ElementHandle hidden = page.addStyleTag(new Page.AddStyleTagOptions()
                .setContent("*, ::placeholder { color: transparent !important; }"));
        BufferedImage behind = screenshot();
        hidden.evaluate("style => style.remove()");

        List<String> faint = new ArrayList<>();
        for( Map<String, Object> line : lines )
        {
            double colour = luminance(number(line, "r"), number(line, "g"), number(line, "b"));
            List<Double> contrasts = new ArrayList<>();
            int left = Math.max(1, (int) number(line, "x")), top = Math.max(0, (int) number(line, "y"));
            int right = Math.min(behind.getWidth() - 1, left + (int) number(line, "width"));
            int bottom = Math.min(behind.getHeight(), top + (int) number(line, "height"));
            for( int y = top; y < bottom; y++ )
            {
                for( int x = left; x < right; x++ )
                {
                    if( contrast(luminance(shown, x, y), luminance(behind, x, y)) < 1.3 ) continue;   // not part of a letter
                    for( int next = x - 1; next <= x + 1; next++ ) contrasts.add(contrast(colour, luminance(behind, next, y)));
                }
            }
            contrasts.sort(null);
            double worst = contrasts.isEmpty() ? 1 : contrasts.get(contrasts.size() / 20);
            if( worst < number(line, "needs") ) faint.add("%s: %.2f:1".formatted(line.get("text"), worst));
        }
        return faint;
    }

    private BufferedImage screenshot() throws IOException
    {
        return ImageIO.read(new ByteArrayInputStream(page.screenshot()));
    }

    private static double number(Map<String, Object> line, String key)
    {
        return ((Number) line.get(key)).doubleValue();
    }

    private static double luminance(BufferedImage image, int x, int y)
    {
        int rgb = image.getRGB(x, y);
        return luminance(rgb >> 16 & 0xff, rgb >> 8 & 0xff, rgb & 0xff);
    }

    /** WCAG's relative luminance of a colour whose channels are 0-255. */
    private static double luminance(double r, double g, double b)
    {
        return 0.2126 * linear(r / 255) + 0.7152 * linear(g / 255) + 0.0722 * linear(b / 255);
    }

    private static double linear(double channel)
    {
        return channel <= 0.04045 ? channel / 12.92 : Math.pow((channel + 0.055) / 1.055, 2.4);
    }

    /** WCAG's contrast ratio, 1 to 21. */
    private static double contrast(double a, double b)
    {
        return (Math.max(a, b) + 0.05) / (Math.min(a, b) + 0.05);
    }

    // ---- Rain, lightning and thunder ----

    /** WCAG 2.3.1: at most three flashes in any one second. A refused flash doesn't count towards the next. */
    @Test
    void flashLimiterAllowsThreeASecond()
    {
        assertEquals("[true,true,true,false,true]", module("/city/flashes.js", """
                (() => {
                  const limiter = m.createFlashLimiter();
                  return JSON.stringify([0, 0.1, 0.2, 0.3, 1.01].map(now => limiter.tryFlash(now)));
                })()"""));
    }

    @Test
    void jaggedKeepsItsEnds()
    {
        assertEquals("[129,true,true]", module("/city/weather.js", """
                (async () => {
                  const THREE = await import('three');
                  const a = new THREE.Vector3(0, 170, 0), b = new THREE.Vector3(5, 2.5, 5);
                  const points = m.jagged(a, b, 7, 0.42);
                  return JSON.stringify([points.length, points[0].equals(a), points.at(-1).equals(b)]);
                })()"""));
    }

    /** Reduced motion asked for while the dictionary is still loading counts too. */
    @Test
    void reducedMotionChosenWhileLoadingCounts()
    {
        newContext(new Browser.NewContextOptions().setReducedMotion(ReducedMotion.NO_PREFERENCE));
        AtomicReference<Route> held = new AtomicReference<>();
        page.route("**/combo/numbers", held::set);
        open(baseUrl);
        page.waitForCondition(() -> held.get() != null);
        page.emulateMedia(new Page.EmulateMediaOptions().setReducedMotion(ReducedMotion.REDUCE));
        held.get().resume();
        openCity();

        assertEquals(0, strikeAndSample("[[0, '314425']]", 0.6).flashes(), "flashes after asking for reduced motion while loading");
    }

    /** Turning on reduced motion while a bolt fades doesn't brighten it: it goes on fading as it was. */
    @Test
    void reducedMotionNeverBrightensABolt()
    {
        String opacities = (String) module("/city/weather.js", """
                (async () => {
                  const THREE = await import('three');
                  const city = { numbers: ['314425'], words: [['CANDLE']], indexOf: new Map([['314425', 0]]) };
                  const scene = new THREE.Scene(), fog = new THREE.Color(0, 0, 0);
                  const weather = m.createWeather({
                    scene, city, fog, sky: fog.clone(),
                    buildings: { flash: new Float32Array(1), heightOf: () => 0.84, flashChanged() {} },
                    uniforms: { uFogDensity: { value: 0.01 }, uFlash: { value: 0 }, uFlashPos: { value: new THREE.Vector3() } },
                    camera: new THREE.PerspectiveCamera(), renderer: { getPixelRatio: () => 1 },
                    reducedMotion: false, random: () => 0.3144255, onStats() {},
                  });
                  weather.strike(0);
                  const bolt = scene.children.find(child => child.isGroup).children[0].material;
                  for (let i = 0; i < 30; i++) weather.step(0.01);   // 0.3 s: its flash is over, the bolt still shows
                  const before = bolt.opacity;
                  weather.setReducedMotion(true);
                  weather.step(0.001);
                  return before + ' ' + bolt.opacity;
                })()""");
        double before = Double.parseDouble(opacities.split(" ")[0]), after = Double.parseDouble(opacities.split(" ")[1]);
        assertTrue(before > 0.1, "the bolt had already gone: " + opacities);
        assertTrue(after <= before + 0.01, "the bolt brightened from " + before + " to " + after);
    }

    /** A rain lookup that strikes its building also hits it; the hit's glow mustn't dim the strike's blaze. */
    @Test
    void strikeOutshinesItsOwnRainHit()
    {
        double peak = ((Number) module("/city/weather.js", """
                (async () => {
                  const THREE = await import('three');
                  const city = { numbers: ['314425'], words: [['CANDLE', 'HANDLE', 'MANTLE']], indexOf: new Map([['314425', 0]]) };
                  const buildings = { flash: new Float32Array(1), heightOf: () => 0.84, flashChanged() {} };
                  const fog = new THREE.Color(0, 0, 0);
                  const weather = m.createWeather({
                    scene: new THREE.Scene(), city, buildings, fog, sky: fog.clone(),
                    uniforms: { uFogDensity: { value: 0.01 }, uFlash: { value: 0 }, uFlashPos: { value: new THREE.Vector3() } },
                    camera: new THREE.PerspectiveCamera(), renderer: { getPixelRatio: () => 1 },
                    reducedMotion: false, random: () => 0.3144255, onStats() {},
                  });
                  weather.setRain(true);
                  weather.step(0.01);   // 4 lookups, all 314425: each will hit it and strike it 0.45 s later
                  weather.setRain(false);
                  let peak = 0;
                  for (let i = 0; i < 60; i++) {
                    weather.step(0.01);
                    peak = Math.max(peak, buildings.flash[0]);
                  }
                  return peak;
                })()""")).doubleValue();
        assertTrue(peak > 2, "the struck building's glow peaked at " + peak);
    }

    /** A dictionary can put more than nine words under one number: every storey keeps its own letters. */
    @Test
    void wordsLayoutFitsAnyNumberOfStoreys()
    {
        assertEquals(true, module("/city/buildings.js", """
                (() => {
                  const tall = Array.from({ length: 12 }, (_, s) => String.fromCharCode(65 + s).repeat(6));
                  const city = { numbers: ['111111', '111112'], words: [tall, ['ZYXWVU']],
                                 brightness: [tall.map((_, s) => 20 + s), [200]] };
                  const { texels, offsets } = m.wordsLayout(city);
                  return city.words.every((words, b) => words.every((word, s) => [...word].every((letter, l) => {
                    const at = (offsets[b] + s * 6 + l) * 4;
                    return texels[at] === letter.charCodeAt(0) - 64 && texels[at + 1] === city.brightness[b][s];
                  })));
                })()"""));
    }

    /** 400 simulated lookups a second; about 1.7% find words. Software rendering can be slow, so it polls. */
    @Test
    void rainCountsLookups()
    {
        openCity();
        page.click("#rain");

        page.waitForFunction("() => parseInt(document.getElementById('rainStats').textContent.replaceAll(',', '')) > 300");
        String stats = page.textContent("#rainStats");
        assertTrue(stats.matches("^[\\d,]+ lookups · [\\d,]+ found words \\(\\d+\\.\\d%\\).*"), stats);
        assertEquals("true", page.getAttribute("#rain", "aria-pressed"));
    }

    /** CANDLE's building, 314425, holds 9 words. The stats line is read in the same task as the strike. */
    @Test
    void strikeCountReadsNaturally()
    {
        openCity();
        String once = (String) page.evaluate(
                "() => { window.city.strike('314425'); return document.getElementById('rainStats').textContent; }");
        assertTrue(once.endsWith(" · 1 strike, last 314425 CANDLE +8"), once);

        String twice = (String) page.evaluate(
                "() => { window.city.strike('314425'); return document.getElementById('rainStats').textContent; }");
        assertTrue(twice.endsWith(" · 2 strikes, last 314425 CANDLE +8"), twice);
    }

    /** Counts the page's WebGL buffer uploads and draw calls in window.gpu. */
    private static final String GPU_COUNTERS = """
            window.gpu = { uploads: 0, draws: 0 };
            const count = (key, names) => {
              for (const name of names) {
                const original = WebGL2RenderingContext.prototype[name];
                WebGL2RenderingContext.prototype[name] = function (...args) { window.gpu[key]++; return original.apply(this, args); };
              }
            };
            count('uploads', ['bufferData', 'bufferSubData']);
            count('draws', ['drawArrays', 'drawElements', 'drawArraysInstanced', 'drawElementsInstanced']);
            """;

    /** The GPU work in the next {@code frames} frames, as {"uploads":n,"draws":n}, after 10 frames for the camera to settle. */
    private String gpuWork(int frames)
    {
        return (String) page.evaluate("""
                async frames => {
                  const frame = () => new Promise(requestAnimationFrame);
                  for (let i = 0; i < 10; i++) await frame();
                  const before = { ...window.gpu };
                  for (let i = 0; i < frames; i++) await frame();
                  return JSON.stringify({ uploads: window.gpu.uploads - before.uploads, draws: window.gpu.draws - before.draws });
                }""", frames);
    }

    /** With the camera still, no rain and nothing glowing, the page neither uploads nor draws: an idle city is free. */
    @Test
    void idleCityDoesNoGpuWork()
    {
        page.addInitScript(GPU_COUNTERS);
        openCity();

        assertEquals("{\"uploads\":0,\"draws\":0}", gpuWork(5), "GPU work in 5 idle frames");
    }

    /** A click that only changes the selection still redraws, so its highlight goes. */
    @Test
    void selectionRedraws()
    {
        page.addInitScript(GPU_COUNTERS);
        openCity();
        gpuWork(0);
        int before = ((Number) page.evaluate("() => window.gpu.draws")).intValue();

        page.mouse().click(640, 30);   // the sky above MANNER's tower: clears the selection
        page.evaluate("async () => { for (let i = 0; i < 3; i++) await new Promise(requestAnimationFrame); }");

        assertEquals("", cardNumber());
        assertTrue(((Number) page.evaluate("() => window.gpu.draws")).intValue() > before, "no redraw after the selection changed");
    }

    /** If the browser takes WebGL away and gives it back (a GPU reset), the idle city is drawn again. */
    @Test
    void cityComesBackAfterTheGpuResets()
    {
        page.addInitScript(GPU_COUNTERS);
        openCity();
        gpuWork(0);
        page.evaluate("""
                async () => {
                  const canvas = document.querySelector('#city canvas');
                  const lose = canvas.getContext('webgl2').getExtension('WEBGL_lose_context');
                  const restored = new Promise(resolve => canvas.addEventListener('webglcontextrestored', resolve, { once: true }));
                  lose.loseContext();
                  await new Promise(resolve => setTimeout(resolve, 50));
                  window.gpu.draws = 0;
                  lose.restoreContext();
                  await restored;
                  for (let i = 0; i < 3; i++) await new Promise(requestAnimationFrame);
                }""");

        assertTrue(((Number) page.evaluate("() => window.gpu.draws")).intValue() > 0, "nothing drawn after WebGL came back");
    }

    /** Keeps the animation frames the page has asked for and not had yet in window.pendingFrames. */
    private static final String FRAME_TRACKER = """
            window.pendingFrames = new Set();
            const request = window.requestAnimationFrame.bind(window), cancel = window.cancelAnimationFrame.bind(window);
            window.requestAnimationFrame = callback => {
              const id = request(time => { window.pendingFrames.delete(id); callback(time); });
              window.pendingFrames.add(id);
              return id;
            };
            window.cancelAnimationFrame = id => { window.pendingFrames.delete(id); cancel(id); };
            """;

    /** Waits until the page's loop has stopped: it's waiting for no animation frame. */
    private void waitForRest()
    {
        page.waitForFunction("() => window.pendingFrames.size === 0", null, new Page.WaitForFunctionOptions().setPollingInterval(50));
    }

    /** Lets the city come to rest, does something to it, and waits for a frame to be drawn. */
    private void assertRedraws(String what, Runnable action)
    {
        waitForRest();
        page.evaluate("() => { window.gpu.draws = 0; }");
        action.run();
        try
        {
            page.waitForFunction("() => window.gpu.draws > 0", null, new Page.WaitForFunctionOptions().setTimeout(10_000));
        }
        catch( TimeoutError e )
        {
            throw new AssertionError("nothing drawn after " + what + ", with the city at rest", e);
        }
    }

    /** An idle city runs no JavaScript either: once nothing has changed for a while, the loop stops. */
    @Test
    void idleCityStopsItsLoop()
    {
        page.addInitScript(FRAME_TRACKER);
        openCity();

        waitForRest();
    }

    /** Anything that changes what's on the screen starts the loop again. */
    @Test
    void restingCityWakesUp()
    {
        page.addInitScript(FRAME_TRACKER);
        page.addInitScript(GPU_COUNTERS);
        openCity();

        assertRedraws("a search", () -> search("HAMMER"));
        assertRedraws("scrolling", () -> {
            page.mouse().move(640, 400);
            page.mouse().wheel(0, 400);
        });
        assertRedraws("resizing", () -> page.setViewportSize(1000, 700));
        assertRedraws("a strike", () -> page.evaluate("() => window.city.strike('314425')"));
        assertRedraws("turning the rain on", () -> page.click("#rain"));
        page.click("#rain");
        assertRedraws("a GPU reset", () -> page.evaluate("""
                async () => {
                  const lose = document.querySelector('#city canvas').getContext('webgl2').getExtension('WEBGL_lose_context');
                  lose.loseContext();
                  await new Promise(resolve => setTimeout(resolve, 50));
                  lose.restoreContext();
                }"""));
        waitForRest();
    }

    /** The tooltip is worked out in a frame, so moving the mouse over a resting city has to ask for one. */
    @Test
    void restingCityStillShowsTooltips()
    {
        page.addInitScript(FRAME_TRACKER);
        openCity();
        waitForRest();
        page.mouse().move(640, 400);   // the opening close-up has MANNER's tower in the middle

        page.waitForSelector("#tip:has-text('314458 MANNER')");
    }

    /** A flight is longer than the pause before the loop stops; the loop has to keep going until it lands. */
    @Test
    void loopRunsForAWholeFlight()
    {
        newContext(new Browser.NewContextOptions().setReducedMotion(ReducedMotion.NO_PREFERENCE).setViewportSize(320, 240));
        page.addInitScript(FRAME_TRACKER);
        openCity();
        search("HAMMER");
        waitForRest();

        Object near = page.evaluate("() => { const n = window.city.pick(160, 130);"
                                    + " return n === null ? null : Math.hypot(+n.slice(3) - 358, +n.slice(0, 3) - 813); }");
        assertTrue(near instanceof Number d && d.doubleValue() <= 3, "the flight to HAMMER stopped short: the middle shows " + near);
    }

    /** From the street, the ground at your feet is dark ground, not fog: fog is worked out per pixel. */
    @Test
    void groundNearTheCameraIsNotFogged() throws IOException
    {
        openCity();   // reduced motion: a cut to the close-up of MANNER's tower
        BufferedImage image = ImageIO.read(new ByteArrayInputStream(page.locator("canvas").screenshot()));

        double ground = meanBlue(image, image.getHeight() - 8, image.getHeight()), sky = meanBlue(image, 0, 8);
        assertTrue(ground < sky - 4, "ground " + ground + " against sky " + sky);
    }

    /** The mean blue level (0-255) of rows {@code from} (inclusive) to {@code to}: lit windows are warm, fog is blue. */
    private static double meanBlue(BufferedImage image, int from, int to)
    {
        long sum = 0;
        for( int y = from; y < to; y++ )
        {
            for( int x = 0; x < image.getWidth(); x++ ) sum += image.getRGB(x, y) & 0xff;
        }
        return (double) sum / ((long) (to - from) * image.getWidth());
    }

    @Test
    void strikeNamesTheBuilding()
    {
        openCity();
        page.click("#rain");

        String stats = (String) page.evaluate(
                "() => { window.city.strike('314425'); return document.getElementById('rainStats').textContent; }");
        assertTrue(stats.endsWith("last 314425 CANDLE +8"), stats);
    }

    /**
     * Strikes buildings and samples the sky's flash level every animation frame, for {@code seconds} of the page's
     * own clock. Page time, not wall time: software WebGL may draw only a few frames a second, and the page counts
     * a slow frame as at most 0.1 s.
     *
     * @param strikes A JavaScript array of [seconds after the start, number] pairs, in order.
     * @return The samples, and how many flashes the page showed meanwhile.
     */
    private Sampled strikeAndSample(String strikes, double seconds)
    {
        Map<?, ?> result = (Map<?, ?>) page.evaluate("async () => {"
                + "  const strikes = " + strikes + ", start = window.city.time(), flashes = window.city.flashes();"
                + "  const samples = [];"
                + "  while (window.city.time() - start < " + seconds + ") {"
                + "    const t = window.city.time() - start;"
                + "    while (strikes.length && strikes[0][0] <= t) window.city.strike(strikes.shift()[1]);"
                + "    samples.push(window.city.skyFlash());"
                + "    await new Promise(requestAnimationFrame);"
                + "  }"
                + "  return {samples, flashes: window.city.flashes() - flashes};"
                + "}");
        List<Double> samples = ((List<?>) result.get("samples")).stream().map(s -> ((Number) s).doubleValue()).toList();
        return new Sampled(samples, ((Number) result.get("flashes")).intValue());
    }

    private record Sampled(List<Double> skyFlash, int flashes)
    {
    }

    @Test
    void reducedMotionNeverFlashes()
    {
        openCity();

        Sampled sampled = strikeAndSample("[[0, '314425']]", 0.6);
        assertTrue(sampled.skyFlash().size() > 1, "too few frames: " + sampled);
        assertEquals(0, sampled.skyFlash().stream().mapToDouble(Double::doubleValue).max().orElseThrow(),
                     "sky flash under reduced motion");
        assertEquals(0, sampled.flashes(), "flashes under reduced motion");
    }

    /**
     * Two strikes 0.1 s apart share the limit: together they flash at least once and at most three times. Each
     * strike has two to four strokes, so without a shared limit they'd flash four to eight times. The page counts
     * its flashes; the sky's rises are checked too, though at a few frames a second strokes merge into one rise.
     */
    @Test
    void overlappingStrikesFlashAtMostThreeTimesASecond()
    {
        newContext(new Browser.NewContextOptions().setReducedMotion(ReducedMotion.NO_PREFERENCE));
        openCity();

        Sampled sampled = strikeAndSample("[[0, '314425'], [0.1, '214458']]", 1.0);
        assertTrue(sampled.flashes() >= 1 && sampled.flashes() <= 3, sampled.flashes() + " flashes in a second");
        int rises = 0;
        boolean low = true;
        for( double level : sampled.skyFlash() )
        {
            if( low && level > 0.05 )
            {
                rises++;
                low = false;
            }
            else if( level < 0.02 ) low = true;
        }
        assertTrue(rises >= 1 && rises <= 3, rises + " rises in a second: " + sampled.skyFlash());
    }

    /** Once a strike is named the stats line is long; it mustn't run into the hint in the corner. */
    @Test
    void rainStatsStayClearOfTheHint()
    {
        openCity();
        page.click("#rain");
        page.evaluate("() => window.city.strike('314425')");

        assertStatsClearOfHint("rain on");

        page.click("#rain");   // the stats line stays when the rain stops
        assertStatsClearOfHint("rain off");
    }

    private void assertStatsClearOfHint(String when)
    {
        BoundingBox stats = page.locator("#rainStats").boundingBox();
        BoundingBox hint = page.isVisible("#hint") ? page.locator("#hint").boundingBox() : null;
        assertTrue(hint == null || stats.x + stats.width <= hint.x || hint.y + hint.height <= stats.y
                   || stats.y + stats.height <= hint.y, "the stats line overlaps the hint, " + when);
    }

    /** Off by default; audio can only start from a click, so the click creates it. */
    @Test
    void thunderStartsOffAndToggles()
    {
        openCity();
        assertEquals("false", page.getAttribute("#thunder", "aria-pressed"));

        page.click("#thunder");
        assertEquals("true", page.getAttribute("#thunder", "aria-pressed"));
    }

    /** Turning thunder off silences thunder already on its way, not just later strikes. */
    @Test
    void thunderOffSilencesThunderOnItsWay()
    {
        page.addInitScript("""
                window.sounds = { started: 0, stopped: 0 };
                const start = AudioBufferSourceNode.prototype.start, stop = AudioBufferSourceNode.prototype.stop;
                AudioBufferSourceNode.prototype.start = function (...args) { window.sounds.started++; return start.apply(this, args); };
                AudioBufferSourceNode.prototype.stop = function (...args) { window.sounds.stopped++; return stop.apply(this, args); };
                """);
        openCity();
        page.click("#thunder");
        page.evaluate("() => window.city.strike('314425')");   // about 330 m away: it arrives about 1 s later
        page.click("#thunder");

        assertEquals("{\"started\":1,\"stopped\":1}", page.evaluate("() => JSON.stringify(window.sounds)"));
    }

    // ---- When the page can't run ----

    /** Some machines have no WebGL (GPU acceleration off, some VMs): the page says so instead of "Loading". */
    @Test
    void noWebGLShowsAnError()
    {
        expectErrors();
        page.addInitScript("""
                const getContext = HTMLCanvasElement.prototype.getContext;
                HTMLCanvasElement.prototype.getContext = function (type, ...args) {
                  return type.startsWith('webgl') ? null : getContext.call(this, type, ...args);
                };
                """);
        open(baseUrl);
        page.waitForSelector("body[data-state='error']");
        assertEquals("Couldn't load the city: it needs WebGL 2, which this browser can't provide.", page.textContent("#status"));
    }

    /** If three.js (or any of the page's modules) can't be fetched, the page says so instead of "Loading". */
    @Test
    void failedScriptShowsAnError()
    {
        expectErrors();
        page.route("**/three.module.js", Route::abort);
        open(baseUrl);
        page.waitForSelector("body[data-state='error']");
        String status = page.textContent("#status");
        assertTrue(status.startsWith("Couldn't load the city"), status);
    }

    // ---- Touch ----

    /**
     * A pinch where one finger barely moves isn't a tap. Real touch events (CDP), since a synthetic pointer can't be
     * captured by the controls.
     */
    @Test
    void pinchIsNotATap()
    {
        newContext(new Browser.NewContextOptions().setReducedMotion(ReducedMotion.REDUCE)
                           .setViewportSize(390, 844).setIsMobile(true).setHasTouch(true));
        openCity();
        search("000000");

        CDPSession cdp = context.newCDPSession(page);
        String still = "{\"x\": 250, \"y\": 200, \"id\": 1}";
        touch(cdp, "touchStart", "{\"x\": 150, \"y\": 500, \"id\": 0}");
        touch(cdp, "touchStart", "{\"x\": 150, \"y\": 500, \"id\": 0}, " + still);
        touch(cdp, "touchMove", "{\"x\": 110, \"y\": 560, \"id\": 0}, " + still);
        touch(cdp, "touchEnd", "{\"x\": 110, \"y\": 560, \"id\": 0}");   // lifts the finger that didn't move
        touch(cdp, "touchEnd", "");

        assertEquals("000000", page.textContent("#card .num"));
    }

    private static void touch(CDPSession cdp, String type, String points)
    {
        cdp.send("Input.dispatchTouchEvent",
                 JsonParser.parseString("{\"type\": \"" + type + "\", \"touchPoints\": [" + points + "]}").getAsJsonObject());
    }
}
