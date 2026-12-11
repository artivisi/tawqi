package id.artivisi.tawqi.ui;

import com.microsoft.playwright.Browser;
import com.microsoft.playwright.BrowserContext;
import com.microsoft.playwright.BrowserType;
import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.Playwright;
import id.artivisi.tawqi.TawqiTestConfig;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.UncheckedIOException;
import javax.imageio.ImageIO;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.rendering.PDFRenderer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.extension.ExtensionContext;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.api.extension.TestWatcher;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;

/**
 * Browser tests against the embedded server. Chromium resolves the installation's sign and
 * verify hostnames to 127.0.0.1, so requests carry the real Host and pass host routing.
 * Screenshots for the user manual are taken only by
 * {@code id.artivisi.tawqi.manual.ManualScreenshotTest}, on its own installation with demo data.
 *
 * <p>System properties: {@code -Dplaywright.headless=false}, {@code -Dplaywright.slowmo=200}.
 * Manual screenshots go to {@code target/user-manual/screenshots/}; a failing test leaves a
 * screenshot and the page HTML in {@code target/playwright-debug/}.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(TawqiTestConfig.class)
@ActiveProfiles("test")
public abstract class PlaywrightTestBase {

    public static final String SIGN_HOST = "sign.test.local";
    public static final String VERIFY_HOST = "verify.test.local";
    /** Hosts of the user-manual installation (id.artivisi.tawqi.manual.ManualScreenshotTest). */
    public static final String MANUAL_SIGN_HOST = "sign.stmik.tazkia.ac.id";
    public static final String MANUAL_VERIFY_HOST = "verify.stmik.tazkia.ac.id";
    public static final Path MANUAL_SCREENSHOTS = Path.of("target", "user-manual", "screenshots");
    private static final Path DEBUG_DIR = Path.of("target", "playwright-debug");

    protected static Playwright playwright;
    protected static Browser browser;
    protected BrowserContext context;
    protected Page page;

    @LocalServerPort
    protected int port;

    @RegisterExtension
    final TestWatcher failureArtifacts = new TestWatcher() {
        @Override
        public void testFailed(ExtensionContext ctx, Throwable cause) {
            captureDebug(ctx.getRequiredTestClass().getSimpleName() + "-" + ctx.getRequiredTestMethod().getName());
        }
    };

    @BeforeAll
    static void launchBrowser() {
        playwright = Playwright.create();
        browser = playwright.chromium().launch(new BrowserType.LaunchOptions()
                .setHeadless(!"false".equals(System.getProperty("playwright.headless")))
                .setSlowMo(Double.parseDouble(System.getProperty("playwright.slowmo", "0")))
                .setArgs(List.of("--host-resolver-rules=" + String.join(", ",
                        List.of(SIGN_HOST, VERIFY_HOST, MANUAL_SIGN_HOST, MANUAL_VERIFY_HOST).stream()
                                .map(h -> "MAP " + h + " 127.0.0.1").toList()))));
    }

    @AfterAll
    static void closeBrowser() {
        if (browser != null) {
            browser.close();
        }
        if (playwright != null) {
            playwright.close();
        }
    }

    /** Phone-sized by default: public pages are opened from a QR scan. */
    @BeforeEach
    void openPage() {
        context = browser.newContext(contextOptions());
        page = context.newPage();
        page.setDefaultTimeout(15_000);
        page.onConsoleMessage(msg -> {
            if ("error".equals(msg.type())) {
                System.err.println("BROWSER ERROR: " + msg.text());
            }
        });
    }

    protected Browser.NewContextOptions contextOptions() {
        return new Browser.NewContextOptions()
                .setViewportSize(390, 844)
                .setDeviceScaleFactor(2)
                .setIsMobile(true)
                .setHasTouch(true)
                .setLocale("id-ID");
    }

    @AfterEach
    void closePage() {
        if (context != null) {
            context.close();
        }
    }

    /** The installation's sign host, as configured in tawqi.hosts.sign for this test's context. */
    protected String signHost() {
        return SIGN_HOST;
    }

    protected String verifyHost() {
        return VERIFY_HOST;
    }

    protected String verifyUrl(String path) {
        return "http://" + verifyHost() + ":" + port + path;
    }

    protected String signUrl(String path) {
        return "http://" + signHost() + ":" + port + path;
    }

    /**
     * From /masuk through the OIDC provider's login form (mock-oauth2-server standing in for the
     * institution's provider); {@code hd} null leaves the claim out.
     */
    protected void oidcLogin(String subject, String mail, boolean verified, String hd) {
        page.waitForURL("**/masuk**");
        page.click("[data-tawqi=login]");
        page.waitForSelector("input[name=username]");
        page.fill("input[name=username]", subject);
        page.fill("textarea[name=claims]", "{\"email\":\"" + mail + "\",\"email_verified\":" + verified
                + (hd == null ? "" : ",\"hd\":\"" + hd + "\"") + "}");
        page.click("input[type=submit]");
        page.waitForURL(url -> url.contains(signHost()) && !url.contains("/login/oauth2/"));
    }

    /**
     * Screenshot for the user manual, referenced from docs/manual as
     * {@code screenshots/<name>.png}: what the browser window shows, as the reader sees it.
     */
    protected void manualScreenshot(String name) {
        page.screenshot(new Page.ScreenshotOptions().setPath(MANUAL_SCREENSHOTS.resolve(name + ".png")));
    }

    /** Screenshot of one part of the page, e.g. a form or a table, scrolled into view. */
    protected void manualScreenshot(String name, Locator part) {
        part.scrollIntoViewIfNeeded();
        part.screenshot(new Locator.ScreenshotOptions().setPath(MANUAL_SCREENSHOTS.resolve(name + ".png")));
    }

    /** Image of one page (1-based) of a PDF, e.g. a document before and after signing. */
    protected void manualScreenshot(String name, byte[] pdf, int pageNumber) {
        try (PDDocument document = Loader.loadPDF(pdf)) {
            BufferedImage image = new PDFRenderer(document).renderImageWithDPI(pageNumber - 1, 150);
            Path target = MANUAL_SCREENSHOTS.resolve(name + ".png");
            Files.createDirectories(target.getParent());
            ImageIO.write(image, "png", target.toFile());
        } catch (IOException e) {
            throw new UncheckedIOException("Rendering page " + pageNumber + " of " + name, e);
        }
    }

    private void captureDebug(String name) {
        if (page == null || page.isClosed()) {
            return;
        }
        try {
            Files.createDirectories(DEBUG_DIR);
            page.screenshot(new Page.ScreenshotOptions().setPath(DEBUG_DIR.resolve(name + ".png")).setFullPage(true));
            Files.writeString(DEBUG_DIR.resolve(name + ".html"), page.content());
            System.err.println("Playwright debug artifacts: " + DEBUG_DIR.resolve(name) + ".{png,html} url=" + page.url());
        } catch (IOException | RuntimeException e) {
            System.err.println("Could not capture Playwright debug artifacts: " + e.getMessage());
        }
    }
}
