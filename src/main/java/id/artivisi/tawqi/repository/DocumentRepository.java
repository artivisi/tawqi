package id.artivisi.tawqi.repository;

import id.artivisi.tawqi.domain.DocumentStatus;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import id.artivisi.tawqi.domain.ApiClient;
import id.artivisi.tawqi.domain.Document;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface DocumentRepository extends JpaRepository<Document, UUID>, JpaSpecificationExecutor<Document> {

    long countByStatusAndDeletedAtIsNull(DocumentStatus status);

    Optional<Document> findTopByApiClientOrderByCreatedAtDesc(ApiClient apiClient);

    Optional<Document> findByDocumentCodeAndDeletedAtIsNull(String documentCode);

    Optional<Document> findByVerificationTokenAndDeletedAtIsNull(String verificationToken);

    Optional<Document> findByExternalReference(String externalReference);

    Optional<Document> findBySignedSha256(String signedSha256);

    @Query(value = "SELECT nextval('document_code_seq')", nativeQuery = true)
    long getNextDocumentCodeSequence();
}
