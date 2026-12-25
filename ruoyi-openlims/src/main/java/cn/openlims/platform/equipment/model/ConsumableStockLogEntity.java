package cn.openlims.platform.equipment.model;

import cn.openlims.platform.equipment.model.EquipmentEnums.StockLogType;
import cn.openlims.platform.identity.model.AccountEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "consumable_stock_logs")
public class ConsumableStockLogEntity {

    @Id
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "consumable_id", nullable = false)
    private ConsumableEntity consumable;

    @Enumerated(EnumType.STRING)
    @Column(name = "log_type", nullable = false, length = 32)
    private StockLogType logType;

    @Column(name = "delta_quantity", nullable = false)
    private int deltaQuantity;

    @Column(name = "balance_after", nullable = false)
    private int balanceAfter;

    @Column(name = "related_ticket_id")
    private UUID relatedTicketId;

    @Column(nullable = false, length = 500)
    private String reason;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "operator_account_id")
    private AccountEntity operator;

    @Column(name = "operator_name", nullable = false, length = 80)
    private String operatorName;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected ConsumableStockLogEntity() { }

    public ConsumableStockLogEntity(
            ConsumableEntity consumable,
            StockLogType logType,
            int deltaQuantity,
            int balanceAfter,
            UUID relatedTicketId,
            String reason,
            AccountEntity operator,
            String operatorName
    ) {
        this.id = UUID.randomUUID();
        this.consumable = consumable;
        this.logType = logType;
        this.deltaQuantity = deltaQuantity;
        this.balanceAfter = balanceAfter;
        this.relatedTicketId = relatedTicketId;
        this.reason = reason;
        this.operator = operator;
        this.operatorName = operatorName;
        this.createdAt = Instant.now();
    }

    public UUID getId() { return id; }
    public ConsumableEntity getConsumable() { return consumable; }
    public StockLogType getLogType() { return logType; }
    public int getDeltaQuantity() { return deltaQuantity; }
    public int getBalanceAfter() { return balanceAfter; }
    public UUID getRelatedTicketId() { return relatedTicketId; }
    public String getReason() { return reason; }
    public AccountEntity getOperator() { return operator; }
    public String getOperatorName() { return operatorName; }
    public Instant getCreatedAt() { return createdAt; }
}
