package id.artivisi.tawqi.service;

import id.artivisi.tawqi.config.TawqiProperties;
import id.artivisi.tawqi.domain.ApiClient;
import id.artivisi.tawqi.domain.PortalAccount;
import id.artivisi.tawqi.domain.Signer;
import id.artivisi.tawqi.domain.SignerType;
import id.artivisi.tawqi.repository.ApiClientRepository;
import id.artivisi.tawqi.repository.PortalAccountRepository;
import id.artivisi.tawqi.repository.SignerCertificateRepository;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.OptionalLong;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.vault.core.VaultTemplate;
import org.springframework.vault.core.VaultTransitOperations;

/**
 * Signer portal accounts (docs/signer-types.md): registration of personal signers, Google
 * login admission, TOTP, and activation. One account per person; one personal signer per
 * position the person holds.
 */
@Service
public class PortalAccountService {

    /** Accepted at the activation of each position; recorded with its SHA-256 in the audit log. */
    public static final String CONSENT_STATEMENT = "Saya menyatakan bahwa setiap dokumen yang saya tandatangani "
            + "melalui layanan ini saya setujui isinya, dan tanda tangan elektronik tersebut memiliki maksud yang sama "
            + "dengan tanda tangan basah saya.";

    private static final Logger log = LoggerFactory.getLogger(PortalAccountService.class);

    private final PortalAccountRepository accountRepository;
    private final SignerCertificateRepository certificateRepository;
    private final ApiClientRepository apiClientRepository;
    private final SignerService signerService;
    private final MailService mailService;
    private final AuditService auditService;
    private final VaultTransitOperations transit;
    private final TawqiProperties properties;

    public PortalAccountService(PortalAccountRepository accountRepository,
                                SignerCertificateRepository certificateRepository,
                                ApiClientRepository apiClientRepository, SignerService signerService,
                                MailService mailService, AuditService auditService, VaultTemplate openBaoTemplate,
                                TawqiProperties properties) {
        this.accountRepository = accountRepository;
        this.certificateRepository = certificateRepository;
        this.apiClientRepository = apiClientRepository;
        this.signerService = signerService;
        this.mailService = mailService;
        this.auditService = auditService;
        this.transit = openBaoTemplate.opsForTransit(properties.openbao().transitMount());
        this.properties = properties;
    }

    // ---------------------------------------------------------------- registration

    /** In-person identity check (docs/manual/01-admin.md §1). */
    public record IdentityCheck(Instant checkedAt, String checkedBy, String documents) {
    }

    /** One position of one person, from the appointment SK. */
    public record PersonalSignerRegistration(
            String username, String displayName, String email, String position,
            String appointmentSkNumber, LocalDate appointmentSkDate, LocalDate termStart, LocalDate termEnd,
            Set<String> documentTypes, Set<String> apiClients, IdentityCheck identityCheck) {
    }

    /**
     * Registers a position. The person's account is created on their first position and
     * reused for later ones (same email). Grants the listed API clients the right to address
     * the signer. Queues the activation invitation.
     */
    @Transactional
    public Signer registerPersonalSigner(PersonalSignerRegistration r, String actor) {
        String email = PortalAccount.normalizeEmail(r.email());
        requireAllowedDomain(email);
        PortalAccount account = accountRepository.findByEmail(email)
                .orElseGet(() -> accountRepository.save(PortalAccount.create(email, actor)));
        if (r.identityCheck() != null && !account.isIdentityChecked()) {
            account.recordIdentityCheck(r.identityCheck().checkedAt(), r.identityCheck().checkedBy(),
                    r.identityCheck().documents(), actor);
            auditService.log("PortalAccount", account.getId(), "IDENTITY_CHECKED", actor, Map.of(
                    "checkedAt", r.identityCheck().checkedAt().toString(),
                    "checkedBy", r.identityCheck().checkedBy(),
                    "documents", r.identityCheck().documents()), null);
        }
        Signer signer = signerService.create(Signer.personal(r.username(), r.displayName(), account, r.position(),
                r.appointmentSkNumber(), r.appointmentSkDate(), r.termStart(), r.termEnd(), actor),
                r.documentTypes(), actor);
        account.getSigners().add(signer);
        for (String clientName : r.apiClients()) {
            ApiClient client = apiClientRepository.findByName(clientName)
                    .orElseThrow(() -> new IllegalArgumentException("Unknown API client: " + clientName));
            client.getSigners().add(signer);
            auditService.log("ApiClient", client.getId(), "SIGNER_GRANTED", actor,
                    Map.of("signer", signer.getUsername()), null);
        }
        mailService.enqueueActivationInvite(email, signer, actor);
        log.info("Registered personal signer {} ({}) for account {}", signer.getUsername(), signer.getPosition(), email);
        return signer;
    }

    // ---------------------------------------------------------------- login

    /** Claims taken from a verified ID token. {@code hostedDomain} is Google's {@code hd}. */
    public record OidcIdentity(String subject, String email, Boolean emailVerified, String hostedDomain) {
    }

    public enum LoginRefusal { EMAIL_NOT_VERIFIED, DOMAIN_NOT_ALLOWED, NOT_REGISTERED, SUBJECT_MISMATCH }

    public static class LoginRefusedException extends RuntimeException {
        private final LoginRefusal reason;

        public LoginRefusedException(LoginRefusal reason, String message) {
            super(message);
            this.reason = reason;
        }

        public LoginRefusal reason() {
            return reason;
        }
    }

    /**
     * Admits a Google login. The account is found by OIDC subject, or at the first login by
     * email (and the subject is bound). Never creates an account.
     */
    @Transactional(noRollbackFor = LoginRefusedException.class)
    public PortalAccount admit(OidcIdentity id, String ipAddress) {
        if (!Boolean.TRUE.equals(id.emailVerified())) {
            throw refused(LoginRefusal.EMAIL_NOT_VERIFIED, id, "email not verified by the identity provider");
        }
        String email = PortalAccount.normalizeEmail(id.email());
        List<String> allowed = properties.portal().allowedEmailDomains();
        if (id.hostedDomain() == null || !allowed.contains(id.hostedDomain()) || !allowed.contains(domainOf(email))) {
            throw refused(LoginRefusal.DOMAIN_NOT_ALLOWED, id, "hd '" + id.hostedDomain() + "', email domain '"
                    + domainOf(email) + "', allowed " + allowed);
        }
        PortalAccount account = accountRepository.findByOidcSubject(id.subject()).orElse(null);
        if (account != null && !account.getEmail().equals(email)) {
            throw refused(LoginRefusal.SUBJECT_MISMATCH, id, "subject is bound to " + account.getEmail());
        }
        if (account == null) {
            account = accountRepository.findByEmail(email)
                    .orElseThrow(() -> refused(LoginRefusal.NOT_REGISTERED, id, "no portal account"));
            if (account.getOidcSubject() != null) {
                throw refused(LoginRefusal.SUBJECT_MISMATCH, id, "account is bound to another subject");
            }
            account.bindOidcSubject(id.subject());
            auditService.log("PortalAccount", account.getId(), "OIDC_SUBJECT_BOUND", email,
                    Map.of("subject", id.subject(), "hd", id.hostedDomain()), ipAddress);
        }
        if (!hasPosition(account) && !account.isAdmin()) {
            throw refused(LoginRefusal.NOT_REGISTERED, id, "account has no position and is not an admin");
        }
        account.recordLogin(Instant.now());
        auditService.log("PortalAccount", account.getId(), "LOGIN", email, Map.of("hd", id.hostedDomain()), ipAddress);
        return account;
    }

    /** Holds at least one personal signer that has not ended. */
    public static boolean hasPosition(PortalAccount account) {
        return account.getSigners().stream().anyMatch(s -> s.getType() == SignerType.PERSONAL && !s.isEnded());
    }

    private LoginRefusedException refused(LoginRefusal reason, OidcIdentity id, String detail) {
        log.warn("Portal login refused ({}) for subject {} email {}: {}", reason, id.subject(), id.email(), detail);
        return new LoginRefusedException(reason, reason + ": " + detail);
    }

    void requireAllowedDomain(String email) {
        if (!properties.portal().allowedEmailDomains().contains(domainOf(email))) {
            throw new IllegalArgumentException("Email " + email + " is outside tawqi.portal.allowed-email-domains "
                    + properties.portal().allowedEmailDomains());
        }
    }

    private static String domainOf(String email) {
        return email.substring(email.lastIndexOf('@') + 1);
    }

    // ---------------------------------------------------------------- TOTP

    public enum TotpResult { ACCEPTED, WRONG, LOCKED, NOT_ENROLLED }

    /**
     * Checks a code for an enrolled account. A code is accepted once (its step must be newer
     * than the last accepted step). Consecutive failures lock TOTP. Commits on every outcome,
     * so counters survive a failing caller.
     */
    @Transactional
    public TotpResult verifyTotp(UUID accountId, String code, String ipAddress) {
        PortalAccount account = account(accountId);
        if (!account.isTotpEnrolled()) {
            return TotpResult.NOT_ENROLLED;
        }
        Instant now = Instant.now();
        if (account.isTotpLocked(now)) {
            return TotpResult.LOCKED;
        }
        String secret = transit.decrypt(properties.openbao().totpSecretKey(), account.getTotpSecretCiphertext());
        OptionalLong step = Totp.verify(secret, code, now);
        if (step.isPresent() && step.getAsLong() > account.getTotpLastStep()) {
            account.recordTotpSuccess(step.getAsLong());
            return TotpResult.ACCEPTED;
        }
        boolean locked = account.recordTotpFailure(properties.portal().totpMaxFailures(),
                now.plus(Duration.ofMinutes(properties.portal().totpLockoutMinutes())));
        auditService.log("PortalAccount", accountId, locked ? "TOTP_LOCKED" : "TOTP_FAILED", account.getEmail(),
                Map.of("replayed", step.isPresent()), ipAddress);
        if (locked) {
            log.warn("TOTP locked for {} until {}", account.getEmail(), account.getTotpLockedUntil());
            return TotpResult.LOCKED;
        }
        return TotpResult.WRONG;
    }

    /** Admin: clears TOTP after a lost phone; the person enrolls again at /aktivasi. */
    @Transactional
    public void resetTotp(String email, String actor) {
        PortalAccount account = accountRepository.findByEmail(PortalAccount.normalizeEmail(email))
                .orElseThrow(() -> new IllegalArgumentException("No portal account: " + email));
        account.resetTotp(actor);
        auditService.log("PortalAccount", account.getId(), "TOTP_RESET", actor, Map.of(), null);
    }

    // ---------------------------------------------------------------- activation

    /** What the activation page shows. {@code pending}: positions without an active certificate. */
    public record ActivationState(PortalAccount account, List<Signer> pending, List<Signer> active,
                                  List<Signer> outOfTerm) {
        public boolean complete() {
            return pending.isEmpty() && account.isTotpEnrolled();
        }
    }

    @Transactional(readOnly = true)
    public ActivationState activationState(UUID accountId) {
        PortalAccount account = account(accountId);
        LocalDate today = LocalDate.now(properties.institution().timeZone());
        List<Signer> pending = new ArrayList<>();
        List<Signer> active = new ArrayList<>();
        List<Signer> outOfTerm = new ArrayList<>();
        for (Signer s : account.getSigners()) {
            if (s.getDeletedAt() != null) {
                continue;
            }
            if (certificateRepository.findBySignerAndActiveTrue(s).isPresent()) {
                active.add(s);
            } else if (!s.isInTerm(today)) {
                outOfTerm.add(s);
            } else {
                pending.add(s);
            }
        }
        return new ActivationState(account, pending, active, outOfTerm);
    }

    public enum ActivationResult { ACTIVATED, IDENTITY_NOT_CHECKED, CONSENT_REQUIRED, WRONG_CODE, LOCKED,
        NOTHING_PENDING }

    /**
     * Activates every pending position, or only enrolls TOTP when every position is active
     * (after a TOTP reset): enrolls TOTP when the account has none
     * ({@code enrollmentSecret} from the page, confirmed by {@code code}), otherwise checks
     * {@code code} against the enrolled secret; records consent; creates the Transit key and
     * issues the certificate per position.
     */
    @Transactional
    public ActivationResult activate(UUID accountId, String enrollmentSecret, String code, boolean consent,
                                     String ipAddress) {
        ActivationState state = activationState(accountId);
        PortalAccount account = state.account();
        if (!account.isIdentityChecked()) {
            return ActivationResult.IDENTITY_NOT_CHECKED;
        }
        if (state.complete()) {
            return ActivationResult.NOTHING_PENDING;
        }
        // Consent is per position; a TOTP-only enrollment (after a reset) has no position to activate.
        if (!state.pending().isEmpty() && !consent) {
            return ActivationResult.CONSENT_REQUIRED;
        }
        Instant now = Instant.now();
        boolean enrolled = !account.isTotpEnrolled();
        if (account.isTotpEnrolled()) {
            TotpResult r = verifyTotp(accountId, code, ipAddress);
            if (r != TotpResult.ACCEPTED) {
                return r == TotpResult.LOCKED ? ActivationResult.LOCKED : ActivationResult.WRONG_CODE;
            }
        } else {
            if (enrollmentSecret == null) {
                throw new IllegalStateException("No enrollment secret in the session for " + account.getEmail());
            }
            OptionalLong step = Totp.verify(enrollmentSecret, code, now);
            if (step.isEmpty()) {
                return ActivationResult.WRONG_CODE;
            }
            account.enrollTotp(transit.encrypt(properties.openbao().totpSecretKey(), enrollmentSecret),
                    step.getAsLong(), now);
            auditService.log("PortalAccount", accountId, "TOTP_ENROLLED", account.getEmail(), Map.of(), ipAddress);
        }
        for (Signer s : state.pending()) {
            s.acceptConsent(now);
            Map<String, Object> details = new LinkedHashMap<>();
            details.put("signer", s.getUsername());
            details.put("position", s.getPosition());
            details.put("consentStatementSha256", Commands.sha256Hex(
                    CONSENT_STATEMENT.getBytes(StandardCharsets.UTF_8)));
            auditService.log("Signer", s.getId(), "CONSENT_ACCEPTED", account.getEmail(), details, ipAddress);
            signerService.issueCertificate(s, account.getEmail());
        }
        mailService.enqueueActivated(account.getEmail(), state.pending(), enrolled, now, ipAddress);
        log.info("Activated {} position(s) for {}", state.pending().size(), account.getEmail());
        return ActivationResult.ACTIVATED;
    }

    @Transactional(readOnly = true)
    public PortalAccount account(UUID accountId) {
        return accountRepository.findById(accountId)
                .orElseThrow(() -> new IllegalStateException("Portal account vanished: " + accountId));
    }

    /** Return link for an activation started from {@code clientName}, if that client has one. */
    @Transactional(readOnly = true)
    public String returnUrl(String clientName) {
        if (clientName == null) {
            return null;
        }
        return apiClientRepository.findByName(clientName).map(ApiClient::getPortalReturnUrl).orElse(null);
    }
}
