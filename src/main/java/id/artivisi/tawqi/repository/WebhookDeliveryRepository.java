package id.artivisi.tawqi.repository;

import id.artivisi.tawqi.domain.WebhookDelivery;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface WebhookDeliveryRepository extends JpaRepository<WebhookDelivery, UUID> {

    List<WebhookDelivery> findByStatusOrderByCreatedAtAsc(WebhookDelivery.Status status);

    List<WebhookDelivery> findByDocumentIdOrderByCreatedAtAsc(UUID documentId);

    List<WebhookDelivery> findTop100ByStatusOrderByCreatedAtDesc(WebhookDelivery.Status status);

    long countByStatus(WebhookDelivery.Status status);
}
