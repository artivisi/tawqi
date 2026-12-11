package id.artivisi.tawqi.functional;

import static com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat;

import id.artivisi.tawqi.service.ApiClientService;
import id.artivisi.tawqi.service.PositionService;
import id.artivisi.tawqi.support.Fixtures;
import id.artivisi.tawqi.ui.PlaywrightTestBase;
import java.time.LocalDate;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.TestPropertySource;

/**
 * Portal login through a provider other than Google (tawqi.portal.sso): the provider's name is
 * shown, no domain claim is required, and the email domain allow-list still applies.
 */
@TestPropertySource(properties = {"tawqi.portal.sso.name=Keycloak Kampus", "tawqi.portal.sso.domain-claim=none"})
class OidcProviderWithoutDomainClaimTest extends PlaywrightTestBase {

    @Autowired
    private Fixtures fixtures;
    @Autowired
    private PositionService positionService;
    @Autowired
    private ApiClientService apiClientService;

    private String email;
    private String subject;

    @BeforeEach
    void setUp() {
        String letterType = fixtures.documentType("SURAT_PENGANTAR_MAGANG", "Surat Pengantar Magang");
        String id = UUID.randomUUID().toString().substring(0, 8);
        email = "kaprodi." + id + "@test.local";
        subject = "sub-" + id;
        String clientName = "siakad-" + id;
        apiClientService.create(clientName, Set.of(letterType), Set.of(), "test");
        var position = positionService.createPosition(new PositionService.NewPosition("kaprodi-" + id,
                "Ketua Program Studi", Set.of(letterType), Set.of(clientName)), "test", null);
        positionService.appoint(new PositionService.Appointment(position.getId(), email, "Rina Hartati, M.Kom.",
                "2024020002", Optional.empty(), "004/SK-SDM/STMIK-TZK/II/2024", LocalDate.of(2024, 2, 19),
                LocalDate.of(2024, 2, 19), LocalDate.now().plusYears(1), Fixtures.pdf(1), true, false), "test", null);
    }

    @Test
    void loginWithoutDomainClaimIsAdmitted() {
        page.navigate(signUrl("/aktivasi"));
        page.waitForURL("**/masuk");
        assertThat(page.locator("[data-tawqi=login]")).hasText("Masuk dengan Keycloak Kampus");

        oidcLogin(subject, email, true, null);

        page.waitForURL("**/aktivasi**");
        assertThat(page.locator("[data-totp-secret]")).isVisible();
    }

    @Test
    void emailDomainIsStillChecked() {
        page.navigate(signUrl("/aktivasi"));

        oidcLogin(subject + "-x", "orang@luar.example", true, null);

        page.waitForURL("**/masuk?ditolak=DOMAIN_NOT_ALLOWED");
        assertThat(page.locator("[data-refusal=DOMAIN_NOT_ALLOWED]")).containsText("akun Keycloak Kampus institusi");
    }
}
