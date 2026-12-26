package cn.openlims.platform.equipment.repository;

import cn.openlims.platform.equipment.model.EquipmentOperationLogEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface EquipmentOperationLogRepository extends JpaRepository<EquipmentOperationLogEntity, UUID> {
    List<EquipmentOperationLogEntity> findTop100ByOrderByCreatedAtDesc();
    List<EquipmentOperationLogEntity> findByTargetTypeAndTargetIdOrderByCreatedAtDesc(String targetType, UUID targetId);
}
