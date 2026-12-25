package cn.openlims.platform.equipment.repository;

import cn.openlims.platform.equipment.model.ConsumableStockLogEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface ConsumableStockLogRepository extends JpaRepository<ConsumableStockLogEntity, UUID> {
    List<ConsumableStockLogEntity> findTop100ByOrderByCreatedAtDesc();
    List<ConsumableStockLogEntity> findByConsumable_IdOrderByCreatedAtDesc(UUID consumableId);
}
