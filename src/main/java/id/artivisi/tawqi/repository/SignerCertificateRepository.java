package id.artivisi.tawqi.repository;

import java.util.List;
import id.artivisi.tawqi.domain.PositionHolder;
import id.artivisi.tawqi.domain.Signer;
import id.artivisi.tawqi.domain.SignerCertificate;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface SignerCertificateRepository extends JpaRepository<SignerCertificate, UUID> {

    /** Institutional key's active certificate. */
    Optional<SignerCertificate> findBySignerAndHolderIsNullAndActiveTrue(Signer signer);

    Optional<SignerCertificate> findByHolderAndActiveTrue(PositionHolder holder);

    List<SignerCertificate> findBySignerOrderByIssuedAtDesc(Signer signer);

    List<SignerCertificate> findAllByOrderByIssuedAtDesc();
}
