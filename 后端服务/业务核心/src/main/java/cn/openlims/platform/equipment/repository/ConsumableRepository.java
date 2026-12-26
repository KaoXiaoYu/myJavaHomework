package cn.openlims.platform.equipment.repository;

import cn.openlims.platform.equipment.model.ConsumableEntity;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ConsumableRepository extends JpaRepository<ConsumableEntity, UUID> {
    List<ConsumableEntity> findAllByOrderByItemCodeAsc();
    Optional<ConsumableEntity> findByItemCodeIgnoreCase(String itemCode);
    boolean existsByItemCodeIgnoreCase(String itemCode);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from ConsumableEntity c where c.id = :id")
    Optional<ConsumableEntity> findLockedById(@Param("id") UUID id);
}
