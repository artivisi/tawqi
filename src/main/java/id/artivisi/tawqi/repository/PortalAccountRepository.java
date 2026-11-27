package id.artivisi.tawqi.repository;

import java.util.List;
import id.artivisi.tawqi.domain.PortalAccount;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PortalAccountRepository extends JpaRepository<PortalAccount, UUID> {

    Optional<PortalAccount> findByEmail(String email);

    Optional<PortalAccount> findByOidcSubject(String oidcSubject);

    List<PortalAccount> findAllByOrderByEmailAsc();

    long countByAdminGrantedAtIsNotNull();

    long countByIdentityCheckedAtIsNull();
}
