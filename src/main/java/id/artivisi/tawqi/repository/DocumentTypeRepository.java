package id.artivisi.tawqi.repository;

import java.util.List;
import id.artivisi.tawqi.domain.DocumentType;
import org.springframework.data.jpa.repository.JpaRepository;

public interface DocumentTypeRepository extends JpaRepository<DocumentType, String> {

    List<DocumentType> findAllByOrderByCodeAsc();
}
