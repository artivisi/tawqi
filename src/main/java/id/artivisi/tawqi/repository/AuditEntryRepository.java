package id.artivisi.tawqi.repository;

import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import id.artivisi.tawqi.domain.AuditEntry;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface AuditEntryRepository extends JpaRepository<AuditEntry, UUID>, JpaSpecificationExecutor<AuditEntry> {

    List<AuditEntry> findByEntityTypeAndEntityIdOrderByCreatedAtDesc(String entityType, UUID entityId);

    List<AuditEntry> findByActionAndCreatedAtGreaterThanEqualOrderByCreatedAtAsc(String action, java.time.Instant since);
}
