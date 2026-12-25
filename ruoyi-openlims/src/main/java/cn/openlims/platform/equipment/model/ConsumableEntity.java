package cn.openlims.platform.equipment.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "lab_consumables")
public class ConsumableEntity {

    @Id
    private UUID id;

    @Column(name = "item_code", nullable = false, unique = true, length = 64)
    private String itemCode;

    @Column(nullable = false, length = 160)
    private String name;

    @Column(length = 160)
    private String specification;

    @Column(nullable = false, length = 64)
    private String category;

    @Column(nullable = false, length = 32)
    private String unit;

    @Column(nullable = false)
    private int quantity;

    @Column(name = "safety_stock", nullable = false)
    private int safetyStock;

    @Column(nullable = false, length = 160)
    private String location;

    @Column(length = 500)
    private String notes;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected ConsumableEntity() { }

    public ConsumableEntity(
            String itemCode,
            String name,
            String specification,
            String category,
            String unit,
            int quantity,
            int safetyStock,
            String location,
            String notes
    ) {
        this.id = UUID.randomUUID();
        this.itemCode = itemCode;
        this.name = name;
        this.specification = specification;
        this.category = category;
        this.unit = unit;
        this.quantity = quantity;
        this.safetyStock = safetyStock;
        this.location = location;
        this.notes = notes;
        Instant now = Instant.now();
        this.createdAt = now;
        this.updatedAt = now;
    }

    public void updateInfo(String name, String specification, String category, String unit, int safetyStock, String location, String notes) {
        this.name = name;
        this.specification = specification;
        this.category = category;
        this.unit = unit;
        this.safetyStock = safetyStock;
        this.location = location;
        this.notes = notes;
        this.updatedAt = Instant.now();
    }

    public void adjustQuantity(int delta) {
        this.quantity += delta;
        this.updatedAt = Instant.now();
    }

    public boolean isLowStock() {
        return quantity <= safetyStock;
    }

    public UUID getId() { return id; }
    public String getItemCode() { return itemCode; }
    public String getName() { return name; }
    public String getSpecification() { return specification; }
    public String getCategory() { return category; }
    public String getUnit() { return unit; }
    public int getQuantity() { return quantity; }
    public int getSafetyStock() { return safetyStock; }
    public String getLocation() { return location; }
    public String getNotes() { return notes; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
