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
}
