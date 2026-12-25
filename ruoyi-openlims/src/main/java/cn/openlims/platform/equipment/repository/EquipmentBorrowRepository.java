package cn.openlims.platform.equipment.repository;

import cn.openlims.platform.equipment.model.EquipmentBorrowEntity;
import cn.openlims.platform.equipment.model.EquipmentEnums.BorrowStatus;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface EquipmentBorrowRepository extends JpaRepository<EquipmentBorrowEntity, UUID> {
    List<EquipmentBorrowEntity> findAllByOrderByCreatedAtDesc();
    List<EquipmentBorrowEntity> findByBorrower_IdOrderByCreatedAtDesc(UUID borrowerId);
    List<EquipmentBorrowEntity> findByEquipment_IdOrderByCreatedAtDesc(UUID equipmentId);
    boolean existsByEquipment_IdAndStatusIn(UUID equipmentId, Collection<BorrowStatus> statuses);
    long countByStatus(BorrowStatus status);
}
