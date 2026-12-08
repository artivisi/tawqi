package id.artivisi.tawqi.repository;

import id.artivisi.tawqi.domain.AdminApiToken;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface AdminApiTokenRepository extends JpaRepository<AdminApiToken, UUID> {

    Optional<AdminApiToken> findByTokenHash(String tokenHash);

    List<AdminApiToken> findAllByOrderByCreatedAtDesc();
}
