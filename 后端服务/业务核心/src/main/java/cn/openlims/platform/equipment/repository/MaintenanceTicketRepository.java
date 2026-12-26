package cn.openlims.platform.equipment.repository;

import cn.openlims.platform.equipment.model.EquipmentEnums.MaintenanceStatus;
import cn.openlims.platform.equipment.model.MaintenanceTicketEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface MaintenanceTicketRepository extends JpaRepository<MaintenanceTicketEntity, UUID> {
    List<MaintenanceTicketEntity> findAllByOrderByCreatedAtDesc();
    List<MaintenanceTicketEntity> findByReporter_IdOrderByCreatedAtDesc(UUID reporterId);
    List<MaintenanceTicketEntity> findByEquipment_IdOrderByCreatedAtDesc(UUID equipmentId);
    boolean existsByEquipment_IdAndStatusIn(UUID equipmentId, Collection<MaintenanceStatus> statuses);
    long countByStatus(MaintenanceStatus status);
}
