package id.artivisi.tawqi.service;

import id.artivisi.tawqi.config.TawqiProperties;
import java.io.StringWriter;
import java.security.KeyFactory;
import java.security.PublicKey;
import java.security.spec.X509EncodedKeySpec;
import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import org.bouncycastle.asn1.x500.X500Name;
import org.bouncycastle.openssl.jcajce.JcaPEMWriter;
import org.bouncycastle.operator.ContentSigner;
import org.bouncycastle.pkcs.PKCS10CertificationRequest;
import org.bouncycastle.pkcs.PKCS10CertificationRequestBuilder;
import org.bouncycastle.pkcs.jcajce.JcaPKCS10CertificationRequestBuilder;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.vault.core.VaultTemplate;
import org.springframework.vault.support.VaultResponse;

@Service
public class OpenBaoPkiService {

    private static final Logger log = LoggerFactory.getLogger(OpenBaoPkiService.class);

    private static final String PKI_ROLE = "signer-cert";

    private final VaultTemplate openBaoTemplate;
    private final TawqiProperties properties;

    public OpenBaoPkiService(VaultTemplate openBaoTemplate, TawqiProperties properties) {
        this.openBaoTemplate = openBaoTemplate;
        this.properties = properties;
    }

    /**
     * Issues a certificate for the public key of a Transit key. The CSR is built here and
     * signed by Transit, then submitted to sign-verbatim so the subject is exactly
     * {@code subject} (CN, title, OU, O) and the certificate expires at {@code notAfter}; the
     * PKI role fixes key usage and the longest validity.
     */
    public CertificateInfo issueCertificateForTransitKey(X500Name subject, String transitKeyName, Instant notAfter) {
        PublicKey publicKey = getTransitPublicKey(transitKeyName);

        ContentSigner csrSigner = new OpenBaoTransitContentSigner(this, transitKeyName);
        PKCS10CertificationRequestBuilder csrBuilder =
                new JcaPKCS10CertificationRequestBuilder(subject, publicKey);
        PKCS10CertificationRequest csr = csrBuilder.build(csrSigner);

        String path = properties.openbao().pkiMount() + "/sign-verbatim/" + PKI_ROLE;
        // The CN is a person or unit name, not a hostname: keep it out of the DNS SANs
        // (OpenBao rejects a CN that does not convert to a DNS name unless excluded).
        VaultResponse response = openBaoTemplate.write(path, Map.of(
                "csr", toPem(csr),
                "not_after", DateTimeFormatter.ISO_INSTANT.format(notAfter.truncatedTo(ChronoUnit.SECONDS)),
                "key_usage", List.of("DigitalSignature", "ContentCommitment"),
                "ext_key_usage", List.of(),
                "exclude_cn_from_sans", true));

        Map<String, Object> data = response == null ? null : response.getData();
        if (data == null) {
            throw new IllegalStateException("OpenBao returned empty response for CSR signing at " + path);
        }
        Object expiration = data.get("expiration");
        if (!(expiration instanceof Number num)) {
            throw new IllegalStateException("OpenBao response has no expiration for certificate at " + path);
        }
        return new CertificateInfo(
                (String) data.get("certificate"),
                (String) data.get("serial_number"),
                (String) data.get("issuing_ca"),
                Instant.ofEpochSecond(num.longValue()));
    }

    /** Creates a non-exportable RSA Transit key and returns its full name (prefix + suffix). */
    public String createTransitKey(String keySuffix) {
        String fullKeyName = properties.openbao().transitKeyPrefix() + keySuffix;
        String path = properties.openbao().transitMount() + "/keys/" + fullKeyName;
        openBaoTemplate.write(path, Map.of("type", "rsa-2048"));
        log.info("Created transit key: {}", fullKeyName);
        return fullKeyName;
    }

    @SuppressWarnings("unchecked")
    public PublicKey getTransitPublicKey(String transitKeyName) {
        String path = properties.openbao().transitMount() + "/keys/" + transitKeyName;
        VaultResponse response = openBaoTemplate.read(path);

        Map<String, Object> data = response == null ? null : response.getData();
        if (data == null) {
            throw new IllegalStateException("OpenBao returned empty response for transit key: " + transitKeyName);
        }
        Map<String, Object> keys = (Map<String, Object>) data.get("keys");
        // Get the latest version's public key
        String latestVersion = String.valueOf(data.get("latest_version"));
        Map<String, Object> keyData = (Map<String, Object>) keys.get(latestVersion);
        String publicKeyPem = (String) keyData.get("public_key");

        return parsePublicKeyPem(publicKeyPem);
    }

    public byte[] signHash(String transitKeyName, byte[] sha256Hash) {
        String path = properties.openbao().transitMount() + "/sign/" + transitKeyName;
        String base64Hash = Base64.getEncoder().encodeToString(sha256Hash);

        VaultResponse response = openBaoTemplate.write(path, Map.of(
                "input", base64Hash,
                "prehashed", true,
                "hash_algorithm", "sha2-256",
                "signature_algorithm", "pkcs1v15"));

        Map<String, Object> data = response == null ? null : response.getData();
        if (data == null || !(data.get("signature") instanceof String signature)) {
            throw new IllegalStateException("OpenBao returned no signature from " + path);
        }
        // Transit signature format: "vault:v<key version>:<base64>" (prefix inherited by OpenBao)
        String base64Sig = signature.substring(signature.lastIndexOf(':') + 1);
        return Base64.getDecoder().decode(base64Sig);
    }

    public void revokeCertificate(String serialNumber) {
        String path = properties.openbao().pkiMount() + "/revoke";
        openBaoTemplate.write(path, Map.of("serial_number", serialNumber));
        log.info("Revoked certificate: {}", serialNumber);
    }

    /** Issuing (intermediate) CA certificate of this installation. */
    public String getCaCertificatePem() {
        return readCertField("/cert/ca");
    }

    /** Current CRL of the issuing CA, PEM. */
    public String getCrlPem() {
        return readCertField("/cert/crl");
    }

    private String readCertField(String suffix) {
        String path = properties.openbao().pkiMount() + suffix;
        VaultResponse response = openBaoTemplate.read(path);
        Map<String, Object> data = response == null ? null : response.getData();
        if (data == null || !(data.get("certificate") instanceof String certificate)) {
            throw new IllegalStateException("OpenBao returned no certificate from " + path);
        }
        return certificate;
    }

    private static PublicKey parsePublicKeyPem(String pem) {
        try {
            String stripped = pem
                    .replace("-----BEGIN PUBLIC KEY-----", "")
                    .replace("-----END PUBLIC KEY-----", "")
                    .replaceAll("\\s", "");
            byte[] decoded = Base64.getDecoder().decode(stripped);
            X509EncodedKeySpec keySpec = new X509EncodedKeySpec(decoded);
            KeyFactory kf = KeyFactory.getInstance("RSA");
            return kf.generatePublic(keySpec);
        } catch (Exception e) {
            throw new IllegalArgumentException("Failed to parse public key PEM", e);
        }
    }

    private static String toPem(PKCS10CertificationRequest csr) {
        try {
            StringWriter sw = new StringWriter();
            try (JcaPEMWriter writer = new JcaPEMWriter(sw)) {
                writer.writeObject(csr);
            }
            return sw.toString();
        } catch (Exception e) {
            throw new IllegalStateException("Failed to encode CSR to PEM", e);
        }
    }
}
