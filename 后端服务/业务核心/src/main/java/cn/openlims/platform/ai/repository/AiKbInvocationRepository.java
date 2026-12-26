package cn.openlims.platform.ai.repository;

import cn.openlims.platform.ai.model.AiKbInvocationEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface AiKbInvocationRepository extends JpaRepository<AiKbInvocationEntity, UUID> {
    List<AiKbInvocationEntity> findTop100ByOrderByCreatedAtDesc();
}
