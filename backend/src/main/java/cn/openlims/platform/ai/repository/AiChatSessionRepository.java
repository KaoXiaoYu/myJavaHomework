package cn.openlims.platform.ai.repository;

import cn.openlims.platform.ai.model.AiChatSessionEntity;
import cn.openlims.platform.ai.model.AiEnums.BusinessContextType;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface AiChatSessionRepository extends JpaRepository<AiChatSessionEntity, UUID> {
    List<AiChatSessionEntity> findByOwnerAccountIdOrderByUpdatedAtDesc(UUID ownerAccountId);
    Optional<AiChatSessionEntity> findFirstByOwnerAccountIdAndBusinessTypeAndBusinessIdOrderByUpdatedAtDesc(
            UUID ownerAccountId, BusinessContextType businessType, String businessId
    );
}
