package cn.openlims.platform.ai.repository;

import cn.openlims.platform.ai.model.AiSkillEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface AiSkillRepository extends JpaRepository<AiSkillEntity, UUID> {
    List<AiSkillEntity> findAllByOrderBySkillNameAsc();
    List<AiSkillEntity> findByEnabledTrueOrderBySkillNameAsc();
    Optional<AiSkillEntity> findBySkillNameIgnoreCase(String skillName);
    boolean existsBySkillNameIgnoreCase(String skillName);
}
