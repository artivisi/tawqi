package id.artivisi.tawqi.repository;

import id.artivisi.tawqi.domain.PositionHolder;
import id.artivisi.tawqi.domain.Signer;
import id.artivisi.tawqi.domain.SigningRequest;
import id.artivisi.tawqi.domain.SigningRequestStatus;
import id.artivisi.tawqi.domain.SigningWorkflow;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface SigningRequestRepository extends JpaRepository<SigningRequest, UUID> {

    List<SigningRequest> findBySignerAndStatus(Signer signer, SigningRequestStatus status);

    List<SigningRequest> findByWorkflowOrderBySequenceOrderAsc(SigningWorkflow workflow);

    /** Requests bound to any of {@code holders} (one person's holdings), newest first. */
    List<SigningRequest> findByHolderInOrderByCreatedAtDesc(List<PositionHolder> holders);

    List<SigningRequest> findByHolderAndStatus(PositionHolder holder, SigningRequestStatus status);

    Optional<SigningRequest> findByWorkflowAndSigner(SigningWorkflow workflow, Signer signer);

    long countBySignerAndStatus(Signer signer, SigningRequestStatus status);
}
