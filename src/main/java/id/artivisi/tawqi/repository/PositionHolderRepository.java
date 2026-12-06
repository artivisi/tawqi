package id.artivisi.tawqi.repository;

import id.artivisi.tawqi.domain.PortalAccount;
import id.artivisi.tawqi.domain.PositionHolder;
import id.artivisi.tawqi.domain.Signer;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface PositionHolderRepository extends JpaRepository<PositionHolder, UUID> {

    /** The holder of {@code position} whose term covers {@code date}; at most one (exclusion constraint). */
    @Query("""
            select h from PositionHolder h
            where h.signer = :position and h.endedAt is null and h.termStart <= :date and h.termEnd >= :date
            """)
    Optional<PositionHolder> findCurrent(Signer position, LocalDate date);

    List<PositionHolder> findBySignerOrderByTermStartDesc(Signer position);

    List<PositionHolder> findByPortalAccountOrderByTermStartDesc(PortalAccount account);

    /** Not ended, term over before {@code date}: their waiting requests are rejected. */
    List<PositionHolder> findByEndedAtIsNullAndTermEndBefore(LocalDate date);
}
