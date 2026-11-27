package id.artivisi.tawqi.repository;

import id.artivisi.tawqi.domain.MailMessage;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface MailMessageRepository extends JpaRepository<MailMessage, UUID> {

    List<MailMessage> findTop20ByStatusAndNextAttemptAtLessThanEqualOrderByNextAttemptAtAsc(
            MailMessage.Status status, Instant now);

    List<MailMessage> findByRecipientOrderByCreatedAtAsc(String recipient);

    List<MailMessage> findTop100ByStatusOrderByCreatedAtDesc(MailMessage.Status status);

    List<MailMessage> findByDocumentIdOrderByCreatedAtAsc(UUID documentId);

    long countByStatus(MailMessage.Status status);
}
