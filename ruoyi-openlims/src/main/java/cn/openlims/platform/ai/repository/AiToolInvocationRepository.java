package cn.openlims.platform.ai.repository;

import cn.openlims.platform.ai.model.AiToolInvocationEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface AiToolInvocationRepository extends JpaRepository<AiToolInvocationEntity, UUID> {
    List<AiToolInvocationEntity> findTop100ByOrderByCreatedAtDesc();
}
