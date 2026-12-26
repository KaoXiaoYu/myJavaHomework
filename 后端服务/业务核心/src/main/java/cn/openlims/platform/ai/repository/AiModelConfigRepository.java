package cn.openlims.platform.ai.repository;

import cn.openlims.platform.ai.model.AiEnums.ModelType;
import cn.openlims.platform.ai.model.AiModelConfigEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface AiModelConfigRepository extends JpaRepository<AiModelConfigEntity, UUID> {
    List<AiModelConfigEntity> findAllByOrderByModelTypeAscIsDefaultDescNameAsc();
    List<AiModelConfigEntity> findByModelType(ModelType modelType);
    Optional<AiModelConfigEntity> findFirstByModelTypeAndIsDefaultTrueAndEnabledTrue(ModelType modelType);
    Optional<AiModelConfigEntity> findFirstByModelTypeAndEnabledTrueOrderByCreatedAtAsc(ModelType modelType);
    boolean existsByNameIgnoreCase(String name);
}
