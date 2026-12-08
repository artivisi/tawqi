package id.artivisi.tawqi.repository;

import id.artivisi.tawqi.domain.DocumentStatus;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import id.artivisi.tawqi.domain.ApiClient;
import id.artivisi.tawqi.domain.Document;
import jakarta.persistence.LockModeType;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface DocumentRepository extends JpaRepository<Document, UUID>, JpaSpecificationExecutor<Document> {

    long countByStatusAndDeletedAtIsNull(DocumentStatus status);

    Optional<Document> findTopByApiClientOrderByCreatedAtDesc(ApiClient apiClient);

    Optional<Document> findByDocumentCodeAndDeletedAtIsNull(String documentCode);

    Optional<Document> findByVerificationTokenAndDeletedAtIsNull(String verificationToken);

    Optional<Document> findByExternalReference(String externalReference);

    Optional<Document> findBySignedSha256(String signedSha256);

    /**
     * The document row locked until the transaction ends. Signing and rejecting take it, so two
     * officials acting on one document at the same moment are applied one after the other, each
     * on the PDF the previous one stored.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select d from Document d where d.id = :id and d.deletedAt is null")
    Optional<Document> findForUpdate(@Param("id") UUID id);

    @Query(value = "SELECT nextval('document_code_seq')", nativeQuery = true)
    long getNextDocumentCodeSequence();
}
