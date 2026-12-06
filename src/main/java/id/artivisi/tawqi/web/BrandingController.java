package id.artivisi.tawqi.web;

import id.artivisi.tawqi.config.TawqiProperties;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

/**
 * The installation's colours and logo (tawqi.branding), served on both hosts: the colours as
 * a stylesheet, since the CSP allows no inline style. Read once at startup; a change of
 * branding takes a restart.
 */
@Controller
public final class BrandingController {

    private final String themeCss;
    private final byte[] logo;
    private final MediaType logoType;

    public BrandingController(TawqiProperties properties) {
        TawqiProperties.Branding b = properties.branding();
        this.themeCss = ":root {\n    --brand-primary: " + b.primaryColor().toLowerCase(Locale.ROOT)
                + ";\n    --brand-accent: " + b.accentColor().toLowerCase(Locale.ROOT) + ";\n}\n";
        try {
            this.logo = Files.readAllBytes(Path.of(b.logo()));
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot read tawqi.branding.logo " + b.logo(), e);
        }
        this.logoType = b.logo().toLowerCase(Locale.ROOT).endsWith(".svg")
                ? MediaType.parseMediaType("image/svg+xml") : MediaType.IMAGE_PNG;
    }

    @GetMapping(path = "/css/theme.css", produces = "text/css")
    public ResponseEntity<String> theme() {
        return ResponseEntity.ok().cacheControl(CacheControl.noCache()).body(themeCss);
    }

    @GetMapping("/brand/logo")
    public ResponseEntity<byte[]> logo() {
        return ResponseEntity.ok().contentType(logoType).cacheControl(CacheControl.noCache()).body(logo.clone());
    }
}
