package id.artivisi.tawqi.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import org.junit.jupiter.api.Test;

/** Pure computation: RFC 6238 Appendix B vectors (SHA1, last six digits) and the acceptance window. */
class TotpTest {

    private static final String RFC_SECRET = Totp.base32OfAscii("12345678901234567890");

    @Test
    void rfc6238Vectors() {
        assertThat(Totp.code(RFC_SECRET, Totp.step(Instant.ofEpochSecond(59L)))).isEqualTo("287082");
        assertThat(Totp.code(RFC_SECRET, Totp.step(Instant.ofEpochSecond(1111111109L)))).isEqualTo("081804");
        assertThat(Totp.code(RFC_SECRET, Totp.step(Instant.ofEpochSecond(1111111111L)))).isEqualTo("050471");
        assertThat(Totp.code(RFC_SECRET, Totp.step(Instant.ofEpochSecond(1234567890L)))).isEqualTo("005924");
        assertThat(Totp.code(RFC_SECRET, Totp.step(Instant.ofEpochSecond(2000000000L)))).isEqualTo("279037");
    }

    @Test
    void acceptsOneStepEitherSideOnly() {
        String secret = Totp.newSecret();
        Instant now = Instant.ofEpochSecond(1_800_000_000L);
        long step = Totp.step(now);
        assertThat(Totp.verify(secret, Totp.code(secret, step - 1), now)).hasValue(step - 1);
        assertThat(Totp.verify(secret, Totp.code(secret, step), now)).hasValue(step);
        assertThat(Totp.verify(secret, Totp.code(secret, step + 1), now)).hasValue(step + 1);
        assertThat(Totp.verify(secret, Totp.code(secret, step - 2), now)).isEmpty();
        assertThat(Totp.verify(secret, Totp.code(secret, step + 2), now)).isEmpty();
    }

    @Test
    void rejectsMalformedCodes() {
        String secret = Totp.newSecret();
        Instant now = Instant.now();
        assertThat(Totp.verify(secret, null, now)).isEmpty();
        assertThat(Totp.verify(secret, "12345", now)).isEmpty();
        assertThat(Totp.verify(secret, "12345a", now)).isEmpty();
    }

    @Test
    void base32RoundTrip() {
        byte[] data = {0, 1, 2, (byte) 0xff, 0x7f, 0x10, 0x20, 0x30, 0x40, 0x50};
        assertThat(Totp.base32Decode(Totp.base32Encode(data))).isEqualTo(data);
        assertThat(Totp.newSecret()).hasSize(32).matches("[A-Z2-7]+");
    }

    @Test
    void otpauthUriCarriesIssuerAndParameters() {
        assertThat(Totp.otpauthUri("STMIK Tazkia", "a@tazkia.ac.id", "ABC"))
                .isEqualTo("otpauth://totp/STMIK%20Tazkia:a%40tazkia.ac.id?secret=ABC&issuer=STMIK%20Tazkia"
                        + "&algorithm=SHA1&digits=6&period=30");
    }
}
