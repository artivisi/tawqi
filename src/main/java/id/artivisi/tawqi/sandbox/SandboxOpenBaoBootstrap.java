package id.artivisi.tawqi.sandbox;

import id.artivisi.tawqi.config.TawqiProperties;
import id.artivisi.tawqi.repository.DocumentTypeRepository;
import java.util.Arrays;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.core.annotation.Order;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;
import org.springframework.vault.core.VaultTemplate;
import org.springframework.vault.support.VaultMount;
import org.springframework.vault.support.VaultResponse;

/**
 * Sets up a dev-mode OpenBao for the sandbox, the same PKI chain and Transit keys that
 * docker/openbao/dev-init.sh creates, so a client's compose file needs no scripts: root CA
 * ({@code pki-root}), the institution's intermediate CA signed by it, the {@code signer-cert}
 * role, and the Transit mount with the webhook and TOTP secret keys. Runs before
 * {@link SandboxSeeder}, with the root token the sandbox authenticates with (profile
 * {@code sandbox}; refused together with {@code prod}).
 *
 * <p>Already set up (the Transit key for TOTP secrets exists): left as it is. Half set up, or
 * not set up while the database already has data: refused, because the certificates in the
 * database were issued by a CA this OpenBao no longer has. OpenBao dev mode keeps nothing across
 * restarts, so the database and OpenBao are reset together ({@code docker compose down -v}).
 *
 * <p>Keys are RSA 2048 here (the script uses 4096 for the CAs) to keep the first start short.
 */
@Component
@Profile("sandbox")
@Order(1)
public class SandboxOpenBaoBootstrap implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(SandboxOpenBaoBootstrap.class);
    private static final String ROOT_MOUNT = "pki-root";

    private final SandboxProperties sandbox;
    private final VaultTemplate vault;
    private final TawqiProperties properties;
    private final Environment environment;
    private final DocumentTypeRepository documentTypeRepository;

    public SandboxOpenBaoBootstrap(SandboxProperties sandbox, VaultTemplate vault, TawqiProperties properties, Environment environment,
                                   DocumentTypeRepository documentTypeRepository) {
        this.sandbox = sandbox;
        this.vault = vault;
        this.properties = properties;
        this.environment = environment;
        this.documentTypeRepository = documentTypeRepository;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (Arrays.asList(environment.getActiveProfiles()).contains("prod")) {
            throw new IllegalStateException("Sandbox refused: profile sandbox is active together with prod");
        }
        if (!sandbox.setUpOpenBao()) {
            log.info("tawqi.sandbox.set-up-open-bao is false: OpenBao is expected to be set up already");
            return;
        }
        TawqiProperties.OpenBao bao = properties.openbao();
        Map<String, VaultMount> mounts = vault.opsForSys().getMounts();
        boolean pkiMounted = mounts.containsKey(bao.pkiMount() + "/");
        boolean transitMounted = mounts.containsKey(bao.transitMount() + "/");
        boolean rootMounted = mounts.containsKey(ROOT_MOUNT + "/");
        if (transitMounted && vault.read(bao.transitMount() + "/keys/" + bao.totpSecretKey()) != null) {
            log.info("OpenBao already set up for the sandbox ({}, {})", bao.pkiMount(), bao.transitMount());
            return;
        }
        if (pkiMounted || transitMounted || rootMounted) {
            throw new IllegalStateException("Sandbox refused: OpenBao is half set up (mounts exist without the "
                    + "Transit keys). Restart OpenBao dev mode (docker compose down -v).");
        }
        if (documentTypeRepository.count() > 0) {
            throw new IllegalStateException("Sandbox refused: the database has data but OpenBao is empty; the "
                    + "certificates in the database were issued by a CA that no longer exists. Reset both "
                    + "(docker compose down -v).");
        }
        String institution = properties.institution().name();
        String verifyHost = properties.hosts().verify();

        mount(ROOT_MOUNT, "pki", "175200h");
        vault.write(ROOT_MOUNT + "/root/generate/internal", Map.of(
                "common_name", "Tawqi Sandbox Root CA", "key_type", "rsa", "key_bits", 2048, "ttl", "175200h"));

        mount(bao.pkiMount(), "pki", "43800h");
        String csr = (String) data(vault.write(bao.pkiMount() + "/intermediate/generate/internal", Map.of(
                "common_name", institution + " Signing CA", "organization", institution,
                "key_type", "rsa", "key_bits", 2048)), "csr");
        String signed = (String) data(vault.write(ROOT_MOUNT + "/root/sign-intermediate", Map.of(
                "csr", csr, "use_csr_values", true, "format", "pem_bundle", "ttl", "43800h")), "certificate");
        vault.write(bao.pkiMount() + "/intermediate/set-signed", Map.of("certificate", signed));
        vault.write(bao.pkiMount() + "/config/urls", Map.of(
                "issuing_certificates", "http://" + verifyHost + "/ca.pem",
                "crl_distribution_points", "http://" + verifyHost + "/crl"));
        vault.write(bao.pkiMount() + "/roles/signer-cert", Map.of(
                "allow_any_name", true, "enforce_hostnames", false, "key_type", "rsa", "key_bits", 2048,
                "max_ttl", "8760h", "key_usage", "DigitalSignature,ContentCommitment", "ext_key_usage", "",
                "no_store", false));

        vault.opsForSys().mount(bao.transitMount(), VaultMount.create("transit"));
        for (String key : new String[] {bao.webhookSecretKey(), bao.totpSecretKey()}) {
            vault.write(bao.transitMount() + "/keys/" + key, Map.of("type", "aes256-gcm96"));
        }
        log.info("OpenBao set up for the sandbox: {} (root {}), {}", bao.pkiMount(), ROOT_MOUNT, bao.transitMount());
    }

    private void mount(String path, String type, String maxLeaseTtl) {
        vault.opsForSys().mount(path, VaultMount.create(type));
        vault.write("sys/mounts/" + path + "/tune", Map.of("max_lease_ttl", maxLeaseTtl));
    }

    private static Object data(VaultResponse response, String field) {
        Map<String, Object> data = response == null ? null : response.getData();
        Object value = data == null ? null : data.get(field);
        if (value == null) {
            throw new IllegalStateException("OpenBao answered without '" + field + "'");
        }
        return value;
    }
}
