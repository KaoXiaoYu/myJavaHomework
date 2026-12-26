package cn.openlims.platform.ai.repository;

import cn.openlims.platform.ai.model.AiKbSegmentEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface AiKbSegmentRepository extends JpaRepository<AiKbSegmentEntity, UUID> {
    List<AiKbSegmentEntity> findByDocumentIdOrderBySegmentIndexAsc(UUID documentId);
    List<AiKbSegmentEntity> findByDocumentIdIn(Collection<UUID> documentIds);
    void deleteByDocumentId(UUID documentId);
    long countByKbId(UUID kbId);
}
