package cn.openlims.platform.ai.repository;

import cn.openlims.platform.ai.model.AiKbDocumentEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface AiKbDocumentRepository extends JpaRepository<AiKbDocumentEntity, UUID> {
    List<AiKbDocumentEntity> findByKbIdOrderByCreatedAtDesc(UUID kbId);
    List<AiKbDocumentEntity> findByEnabledTrue();
    List<AiKbDocumentEntity> findByKbIdAndEnabledTrue(UUID kbId);
    boolean existsByKbIdAndFileNameIgnoreCase(UUID kbId, String fileName);
    long countByKbId(UUID kbId);
    long countByKbIdAndEnabledTrue(UUID kbId);
}
