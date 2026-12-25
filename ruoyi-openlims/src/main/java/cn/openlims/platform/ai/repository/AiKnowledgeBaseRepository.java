package cn.openlims.platform.ai.repository;

import cn.openlims.platform.ai.model.AiKnowledgeBaseEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface AiKnowledgeBaseRepository extends JpaRepository<AiKnowledgeBaseEntity, UUID> {
    List<AiKnowledgeBaseEntity> findAllByOrderByCreatedAtAsc();
    Optional<AiKnowledgeBaseEntity> findByNameIgnoreCase(String name);
}
