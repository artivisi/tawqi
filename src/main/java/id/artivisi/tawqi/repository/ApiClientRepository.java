package id.artivisi.tawqi.repository;

import java.util.List;
import id.artivisi.tawqi.domain.ApiClient;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ApiClientRepository extends JpaRepository<ApiClient, UUID> {

    Optional<ApiClient> findByKeyHash(String keyHash);

    boolean existsByName(String name);

    Optional<ApiClient> findByName(String name);

    List<ApiClient> findAllByOrderByNameAsc();
}
