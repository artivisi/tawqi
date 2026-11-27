package id.artivisi.tawqi.service;

import id.artivisi.tawqi.config.TawqiProperties;
import id.artivisi.tawqi.domain.Document;
import id.artivisi.tawqi.domain.MailMessage;
import id.artivisi.tawqi.domain.Signer;
import id.artivisi.tawqi.domain.SigningRequest;
import id.artivisi.tawqi.repository.MailMessageRepository;
import id.artivisi.tawqi.repository.SigningRequestRepository;
import java.time.Duration;
import java.time.Instant;
import java.time.format.DateTimeFormatter;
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
 * Activation invitations and "document waiting for you" notices. A message is written to
 * {@code mail_outbox} in the transaction that causes it and sent by {@link #sendDue()}, which
 * the scheduler runs every {@code tawqi.mail.poll-seconds}. A failure is retried; after the
 * last retry the message stays FAILED and is logged at ERROR. The document flow never waits
 * for email.
 */
@Service
public class MailService {

    private static final Logger log = LoggerFactory.getLogger(MailService.class);
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.of("id"));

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
        Signer signer = request.getSigner();
        Document doc = request.getWorkflow().getDocument();
        String link = properties.hosts().signBaseUrl() + "dokumen/" + doc.getId();
        String from = doc.getApiClient() != null ? doc.getApiClient().getName() : doc.getSubmittedBy();
        String subject = "Menunggu tanda tangan: " + doc.getTitle();
        String body = lines(
                "Yth. " + signer.getDisplayName() + ",",
                "",
                "Dokumen berikut menunggu tanda tangan elektronik sebagai " + signer.getPosition() + ".",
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
                "Login dengan akun Google institusi, baca dokumen, lalu masukkan kode dari aplikasi authenticator "
                        + "untuk menandatangani.",
                "",
                "Email ini dikirim otomatis oleh layanan tanda tangan elektronik " + properties.institution().name()
                        + ".");
        repository.save(new MailMessage(MailMessage.Kind.SIGNATURE_REQUESTED, signer.getPortalAccount().getEmail(),
                subject, body, doc, Instant.now(), "system"));
    }

    /** Invitation to activate a newly registered position. */
    public void enqueueActivationInvite(String email, Signer signer, String actor) {
        String institution = properties.institution().name();
        String body = lines(
                "Yth. " + signer.getDisplayName() + ",",
                "",
                "Jabatan berikut didaftarkan sebagai penanda tangan elektronik " + institution + ":",
                signer.getPosition() + " (SK " + signer.getAppointmentSkNumber() + ")",
                "",
                "Aktivasi tanda tangan elektronik:",
                properties.hosts().signBaseUrl() + "aktivasi",
                "",
                "Login dengan akun Google institusi (" + email + "). Siapkan aplikasi authenticator di ponsel, "
                        + "misalnya Google Authenticator atau Microsoft Authenticator.",
                "",
                "Email ini dikirim otomatis oleh layanan tanda tangan elektronik " + institution + ".");
        repository.save(new MailMessage(MailMessage.Kind.ACTIVATION_INVITE, email,
                "Aktivasi tanda tangan elektronik " + institution, body, null, Instant.now(), actor));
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
            error = e.getClass().getSimpleName() + ": " + e.getMessage();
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
                                .multipliedBy(attemptsSoFar + 1)));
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
