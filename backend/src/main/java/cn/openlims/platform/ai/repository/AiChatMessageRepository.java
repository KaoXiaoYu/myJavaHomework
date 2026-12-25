package cn.openlims.platform.ai.repository;

import cn.openlims.platform.ai.model.AiChatMessageEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface AiChatMessageRepository extends JpaRepository<AiChatMessageEntity, UUID> {
    List<AiChatMessageEntity> findBySessionIdOrderByCreatedAtAsc(UUID sessionId);
    List<AiChatMessageEntity> findTop100ByRoleOrderByCreatedAtDesc(String role);
}
