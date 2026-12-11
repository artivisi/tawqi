package id.artivisi.tawqi.service;

import id.artivisi.tawqi.config.TawqiProperties;
import id.artivisi.tawqi.domain.Document;
import id.artivisi.tawqi.domain.MailMessage;
import id.artivisi.tawqi.domain.PositionHolder;
import id.artivisi.tawqi.domain.SigningRequest;
import id.artivisi.tawqi.repository.MailMessageRepository;
import id.artivisi.tawqi.repository.SigningRequestRepository;
import java.time.Duration;
import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Locale;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.event.EventListener;
import org.springframework.mail.MailException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Activation invitations, "document waiting for you" notices, and detection notices: every
 * activation or authenticator enrollment (to the official and
 * {@code tawqi.mail.security-notice-recipients}) and every personal signature (to the official). A message is written to
 * {@code mail_outbox} in the transaction that causes it and sent by {@link #sendDue()}, which
 * the scheduler runs every {@code tawqi.mail.poll-seconds}. A failure is retried; after the
 * last retry the message stays FAILED and is logged at ERROR. The document flow never waits
 * for email.
 */
@Service
public class MailService {

    private static final Logger log = LoggerFactory.getLogger(MailService.class);
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.of("id"));
    private static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("d MMMM yyyy HH:mm:ss z",
            Locale.of("id"));

    private final MailMessageRepository repository;
    private final SigningRequestRepository signingRequestRepository;
    private final JavaMailSender sender;
    private final TransactionTemplate tx;
    private final TawqiProperties properties;
    private final AuditService auditService;

    public MailService(MailMessageRepository repository, SigningRequestRepository signingRequestRepository,
                       JavaMailSender sender, TransactionTemplate tx, TawqiProperties properties, AuditService auditService) {
        this.repository = repository;
        this.signingRequestRepository = signingRequestRepository;
        this.sender = sender;
        this.tx = tx;
        this.properties = properties;
        this.auditService = auditService;
    }

    /** Runs inside the publishing transaction (SigningService). */
    @EventListener
    public void onSignatureRequested(SignatureRequested event) {
        SigningRequest request = signingRequestRepository.findById(event.signingRequestId())
                .orElseThrow(() -> new IllegalStateException("Signing request vanished: " + event.signingRequestId()));
        PositionHolder holder = request.getHolder();
        Document doc = request.getWorkflow().getDocument();
        String link = properties.hosts().signBaseUrl() + "dokumen/" + doc.getId();
        String from = doc.getApiClient() != null ? doc.getApiClient().getName() : doc.getSubmittedBy();
        String subject = "Menunggu tanda tangan: " + doc.getTitle();
        String body = lines(
                "Yth. " + holder.getDisplayName() + ",",
                "",
                "Dokumen berikut menunggu tanda tangan elektronik sebagai " + holder.getPosition() + ".",
                "",
                "Jenis dokumen : " + doc.getDocumentType().getName(),
                "Judul         : " + doc.getTitle(),
                "Atas nama     : " + doc.getSubjectName(),
                "Tanggal terbit: " + DATE.format(doc.getIssueDate()),
                "Kode dokumen  : " + doc.getDocumentCode(),
                "Dikirim oleh  : " + from,
                "",
                "Buka dokumen:",
                link,
                "",
                "Login dengan akun " + properties.portal().sso().name() + " institusi, baca dokumen, lalu masukkan kode dari aplikasi authenticator "
                        + "untuk menandatangani.",
                "",
                "Email ini dikirim otomatis oleh layanan tanda tangan elektronik " + properties.institution().name()
                        + ".");
        repository.save(new MailMessage(MailMessage.Kind.SIGNATURE_REQUESTED, holder.getPortalAccount().getEmail(),
                subject, body, doc, Instant.now(), "system"));
    }

    /** Invitation to activate a new appointment. */
    public void enqueueActivationInvite(PositionHolder holder, String actor) {
        String email = holder.getPortalAccount().getEmail();
        String institution = properties.institution().name();
        String body = lines(
                "Yth. " + holder.getDisplayName() + ",",
                "",
                "Jabatan berikut didaftarkan sebagai penanda tangan elektronik " + institution + ":",
                holder.getPosition() + " (SK " + holder.getAppointmentSkNumber() + ", masa jabatan "
                        + DATE.format(holder.getTermStart()) + " sampai " + DATE.format(holder.getTermEnd()) + ")",
                "",
                "Aktivasi tanda tangan elektronik:",
                properties.hosts().signBaseUrl() + "aktivasi",
                "",
                "Login dengan akun " + properties.portal().sso().name() + " institusi (" + email + "). Siapkan aplikasi authenticator di ponsel, "
                        + "misalnya Google Authenticator atau Microsoft Authenticator.",
                "",
                "Email ini dikirim otomatis oleh layanan tanda tangan elektronik " + institution + ".");
        repository.save(new MailMessage(MailMessage.Kind.ACTIVATION_INVITE, email,
                "Aktivasi tanda tangan elektronik " + institution, body, null, Instant.now(), actor));
    }

    /**
     * Invitation to activate again after the certificate was superseded (holder or position
     * renamed); the holding and the documents waiting for it continue.
     */
    public void enqueueReactivationInvite(PositionHolder holder, String reason, String actor) {
        String email = holder.getPortalAccount().getEmail();
        String institution = properties.institution().name();
        String body = lines(
                "Yth. " + holder.getDisplayName() + ",",
                "",
                "Data penanda tangan elektronik " + institution + " berikut diubah:",
                reason,
                "",
                "Sertifikat lama dicabut karena nama atau jabatan di dalamnya tidak lagi sesuai. Jabatan dan "
                        + "dokumen yang menunggu tanda tangan tetap berlaku. Aktifkan kembali tanda tangan "
                        + "elektronik untuk sertifikat baru atas nama dan jabatan berikut:",
                holder.getDisplayName() + ", " + holder.getPosition(),
                "",
                properties.hosts().signBaseUrl() + "aktivasi",
                "",
                "Login dengan akun " + properties.portal().sso().name() + " institusi (" + email + ") dan masukkan kode dari aplikasi "
                        + "authenticator yang sudah terdaftar.",
                "",
                "Email ini dikirim otomatis oleh layanan tanda tangan elektronik " + institution + ".");
        repository.save(new MailMessage(MailMessage.Kind.ACTIVATION_INVITE, email,
                "Aktivasi ulang tanda tangan elektronik " + institution, body, null, Instant.now(), actor));
    }

    /** Runs inside the signing transaction (SigningService#sign). */
    @EventListener
    public void onSignatureMade(SignatureMade event) {
        SigningRequest request = signingRequestRepository.findById(event.signingRequestId())
                .orElseThrow(() -> new IllegalStateException("Signing request vanished: " + event.signingRequestId()));
        PositionHolder holder = request.getHolder();
        Document doc = request.getWorkflow().getDocument();
        String body = lines(
                "Yth. " + holder.getDisplayName() + ",",
                "",
                "Dokumen berikut sudah ditandatangani secara elektronik sebagai " + holder.getPosition() + ".",
                "",
                "Jenis dokumen : " + doc.getDocumentType().getName(),
                "Judul         : " + doc.getTitle(),
                "Atas nama     : " + doc.getSubjectName(),
                "Kode dokumen  : " + doc.getDocumentCode(),
                "Waktu         : " + dateTime(request.getSignedAt()),
                "Alamat IP     : " + event.ipAddress(),
                "",
                "Dokumen:",
                properties.hosts().signBaseUrl() + "dokumen/" + doc.getId(),
                "",
                "Jika tanda tangan ini tidak dibuat sendiri oleh pemilik jabatan, segera hubungi admin layanan "
                        + "tanda tangan elektronik untuk mencabut sertifikat.",
                "",
                "Email ini dikirim otomatis oleh layanan tanda tangan elektronik " + properties.institution().name()
                        + ".");
        repository.save(new MailMessage(MailMessage.Kind.SIGNED, holder.getPortalAccount().getEmail(),
                "Sudah ditandatangani: " + doc.getTitle(), body, doc, Instant.now(), "system"));
    }

    /**
     * Activation of positions and/or enrollment of an authenticator, to the official and to
     * every security notice recipient. {@code activated} is empty for a re-enrollment after
     * a TOTP reset.
     */
    public void enqueueActivated(String email, List<PositionHolder> activated, boolean authenticatorEnrolled,
                                 Instant at, String ipAddress) {
        List<String> what = new ArrayList<>();
        if (authenticatorEnrolled) {
            what.add("- Aplikasi authenticator didaftarkan untuk akun ini.");
        }
        for (PositionHolder h : activated) {
            what.add("- Jabatan diaktifkan: " + h.getPosition() + " (SK " + h.getAppointmentSkNumber() + ")");
        }
        if (what.isEmpty()) {
            throw new IllegalArgumentException("Activation notice for " + email + " with nothing activated");
        }
        String institution = properties.institution().name();
        String body = lines(
                "Akun penanda tangan elektronik " + email + ":",
                "",
                String.join("\n", what),
                "",
                "Waktu    : " + dateTime(at),
                "Alamat IP: " + ipAddress,
                "",
                "Akun ini sekarang dapat menandatangani dokumen. Jika aktivasi ini tidak dilakukan sendiri oleh "
                        + "pemilik akun, segera hubungi admin layanan tanda tangan elektronik untuk mencabut "
                        + "sertifikat dan menghapus pendaftaran authenticator.",
                "",
                "Email ini dikirim ke pemilik akun dan ke " + String.join(", ",
                        properties.mail().securityNoticeRecipients()) + ".",
                "Email ini dikirim otomatis oleh layanan tanda tangan elektronik " + institution + ".");
        String subject = "Aktivasi penanda tangan: " + email;
        List<String> recipients = new ArrayList<>();
        recipients.add(email);
        recipients.addAll(properties.mail().securityNoticeRecipients());
        for (String to : recipients) {
            repository.save(new MailMessage(MailMessage.Kind.ACTIVATED, to, subject, body, null, Instant.now(),
                    email));
        }
    }

    private String dateTime(Instant at) {
        return DATE_TIME.format(at.atZone(properties.institution().timeZone()));
    }

    private static String lines(String... lines) {
        return String.join("\n", lines) + "\n";
    }

    /** Admin retry of a FAILED message; the poller sends it. */
    @Transactional
    public void retry(UUID messageId, String actor, String ipAddress) {
        MailMessage m = repository.findById(messageId)
                .orElseThrow(() -> new Exceptions.NotFoundException("Mail not found: " + messageId));
        if (m.getStatus() != MailMessage.Status.FAILED) {
            throw new Exceptions.ConflictException("Mail " + messageId + " is " + m.getStatus());
        }
        m.requeue(Instant.now(), actor);
        auditService.log("MailMessage", messageId, "RETRY_REQUESTED", actor,
                Map.of("kind", m.getKind().name(), "recipient", m.getRecipient()), ipAddress);
    }

    /** Sends every due PENDING message; called by {@code MailScheduling}. */
    public void sendDue() {
        List<UUID> due = tx.execute(s -> repository
                .findTop20ByStatusAndNextAttemptAtLessThanEqualOrderByNextAttemptAtAsc(MailMessage.Status.PENDING,
                        Instant.now())
                .stream().map(MailMessage::getId).toList());
        for (UUID id : due) {
            send(id);
        }
    }

    private void send(UUID id) {
        MailMessage m = tx.execute(s -> repository.findById(id).orElseThrow());
        String error = null;
        try {
            SimpleMailMessage mail = new SimpleMailMessage();
            mail.setFrom(properties.mail().from());
            mail.setTo(m.getRecipient());
            mail.setSubject(m.getSubject());
            mail.setText(m.getBody());
            sender.send(mail);
        } catch (MailException e) {
            error = Errors.describe(e);
        }
        String failure = error;
        int attemptsSoFar = m.getAttempts();
        boolean finalAttempt = attemptsSoFar >= properties.mail().retryCount();
        tx.executeWithoutResult(s -> {
            MailMessage row = repository.findById(id).orElseThrow();
            Instant now = Instant.now();
            if (failure == null) {
                row.recordSuccess(now);
            } else {
                row.recordFailure(failure, now, finalAttempt ? null
                        : now.plus(Duration.ofSeconds(properties.mail().retryDelaySeconds())
                                .multipliedBy(attemptsSoFar + 1L)));
            }
        });
        if (failure == null) {
            log.info("Mail {} {} sent to {}", id, m.getKind(), m.getRecipient());
        } else if (finalAttempt) {
            log.error("Mail {} {} to {} FAILED after {} attempts: {}", id, m.getKind(), m.getRecipient(),
                    attemptsSoFar + 1, failure);
        } else {
            log.warn("Mail {} {} to {} attempt {} failed: {}", id, m.getKind(), m.getRecipient(),
                    attemptsSoFar + 1, failure);
        }
    }
}
