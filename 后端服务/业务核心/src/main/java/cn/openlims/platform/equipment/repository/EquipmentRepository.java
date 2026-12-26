package cn.openlims.platform.equipment.repository;

import cn.openlims.platform.equipment.model.EquipmentEntity;
import cn.openlims.platform.equipment.model.EquipmentEnums.EquipmentStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface EquipmentRepository extends JpaRepository<EquipmentEntity, UUID> {
    List<EquipmentEntity> findAllByOrderByAssetCodeAsc();
    Optional<EquipmentEntity> findByAssetCodeIgnoreCase(String assetCode);
    boolean existsByAssetCodeIgnoreCase(String assetCode);
    long countByStatus(EquipmentStatus status);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select e from EquipmentEntity e where e.id = :id")
    Optional<EquipmentEntity> findLockedById(@Param("id") UUID id);
}
