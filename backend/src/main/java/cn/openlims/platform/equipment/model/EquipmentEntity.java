package cn.openlims.platform.equipment.model;

import cn.openlims.platform.equipment.model.EquipmentEnums.EquipmentCategory;
import cn.openlims.platform.equipment.model.EquipmentEnums.EquipmentStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

@Entity
@Table(name = "lab_equipments")
public class EquipmentEntity {

    @Id
    private UUID id;

    @Column(name = "asset_code", nullable = false, unique = true, length = 64)
    private String assetCode;

    @Column(nullable = false, length = 160)
    private String name;

    @Column(length = 120)
    private String model;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    private EquipmentCategory category;

    @Column(nullable = false, length = 160)
    private String location;

    @Column(name = "custodian_name", length = 80)
    private String custodianName;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    private EquipmentStatus status;

    @Column(name = "purchase_date")
    private LocalDate purchaseDate;

    @Column(name = "warranty_until")
    private LocalDate warrantyUntil;

    @Column(name = "manual_hint", length = 240)
    private String manualHint;

    @Column(columnDefinition = "TEXT")
    private String specs;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected EquipmentEntity() { }

    public EquipmentEntity(
            String assetCode,
            String name,
            String model,
            EquipmentCategory category,
            String location,
            String custodianName,
            LocalDate purchaseDate,
            LocalDate warrantyUntil,
            String manualHint,
            String specs
    ) {
        this.id = UUID.randomUUID();
        this.assetCode = assetCode;
        this.name = name;
        this.model = model;
        this.category = category;
        this.location = location;
        this.custodianName = custodianName;
        this.status = EquipmentStatus.AVAILABLE;
        this.purchaseDate = purchaseDate;
        this.warrantyUntil = warrantyUntil;
        this.manualHint = manualHint;
        this.specs = specs;
        Instant now = Instant.now();
        this.createdAt = now;
        this.updatedAt = now;
    }

    public void updateInfo(
            String name,
            String model,
            EquipmentCategory category,
            String location,
            String custodianName,
            LocalDate purchaseDate,
            LocalDate warrantyUntil,
            String manualHint,
            String specs
    ) {
        this.name = name;
        this.model = model;
        this.category = category;
        this.location = location;
        this.custodianName = custodianName;
        this.purchaseDate = purchaseDate;
        this.warrantyUntil = warrantyUntil;
        this.manualHint = manualHint;
        this.specs = specs;
        this.updatedAt = Instant.now();
    }

    public void changeStatus(EquipmentStatus next) {
        this.status = next;
        this.updatedAt = Instant.now();
    }

    public UUID getId() { return id; }
    public String getAssetCode() { return assetCode; }
    public String getName() { return name; }
    public String getModel() { return model; }
    public EquipmentCategory getCategory() { return category; }
    public String getLocation() { return location; }
    public String getCustodianName() { return custodianName; }
    public EquipmentStatus getStatus() { return status; }
    public LocalDate getPurchaseDate() { return purchaseDate; }
    public LocalDate getWarrantyUntil() { return warrantyUntil; }
    public String getManualHint() { return manualHint; }
    public String getSpecs() { return specs; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
