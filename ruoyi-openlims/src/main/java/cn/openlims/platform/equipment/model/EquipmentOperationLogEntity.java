package cn.openlims.platform.equipment.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "equipment_operation_logs")
public class EquipmentOperationLogEntity {

    @Id
    private UUID id;

    @Column(name = "target_type", nullable = false, length = 32)
    private String targetType;

    @Column(name = "target_id", nullable = false)
    private UUID targetId;

    @Column(nullable = false, length = 64)
    private String action;

    @Column(nullable = false, length = 500)
    private String detail;

    @Column(name = "operator_name", nullable = false, length = 80)
    private String operatorName;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected EquipmentOperationLogEntity() { }

    public EquipmentOperationLogEntity(String targetType, UUID targetId, String action, String detail, String operatorName) {
        this.id = UUID.randomUUID();
        this.targetType = targetType;
        this.targetId = targetId;
        this.action = action;
        this.detail = detail;
        this.operatorName = operatorName;
        this.createdAt = Instant.now();
    }

    public UUID getId() { return id; }
    public String getTargetType() { return targetType; }
    public UUID getTargetId() { return targetId; }
    public String getAction() { return action; }
    public String getDetail() { return detail; }
    public String getOperatorName() { return operatorName; }
    public Instant getCreatedAt() { return createdAt; }
}
