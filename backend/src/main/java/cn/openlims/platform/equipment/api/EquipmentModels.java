package cn.openlims.platform.equipment.api;

import cn.openlims.platform.equipment.model.EquipmentEnums.BorrowStatus;
import cn.openlims.platform.equipment.model.EquipmentEnums.EquipmentCategory;
import cn.openlims.platform.equipment.model.EquipmentEnums.EquipmentStatus;
import cn.openlims.platform.equipment.model.EquipmentEnums.MaintenanceStatus;
import cn.openlims.platform.equipment.model.EquipmentEnums.MaintenanceUrgency;
import cn.openlims.platform.equipment.model.EquipmentEnums.ReturnCondition;
import cn.openlims.platform.equipment.model.EquipmentEnums.StockLogType;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class EquipmentModels {
    private EquipmentModels() { }

    public record EquipmentRequest(
            @NotBlank @Size(max = 64) String assetCode,
            @NotBlank @Size(max = 160) String name,
            @Size(max = 120) String model,
            @NotNull EquipmentCategory category,
            @NotBlank @Size(max = 160) String location,
            @Size(max = 80) String custodianName,
            LocalDate purchaseDate,
            LocalDate warrantyUntil,
            @Size(max = 240) String manualHint,
            @Size(max = 2000) String specs
    ) { }

    public record EquipmentView(
            UUID id,
            String assetCode,
            String name,
            String model,
            EquipmentCategory category,
            String categoryLabel,
            String location,
            String custodianName,
            EquipmentStatus status,
            String statusLabel,
            LocalDate purchaseDate,
            LocalDate warrantyUntil,
            String manualHint,
            String specs,
            Instant updatedAt
    ) { }

    public record BorrowCreateRequest(
            @NotNull UUID equipmentId,
            @NotBlank @Size(max = 500) String purpose,
            @NotNull LocalDate expectedReturnDate
    ) { }

    public record BorrowReviewRequest(
            boolean approved,
            @Size(max = 500) String comment
    ) { }

    public record BorrowReturnRequest(
            @NotNull ReturnCondition condition,
            @Size(max = 500) String note
    ) { }

    public record BorrowView(
            UUID id,
            String requestNo,
            UUID equipmentId,
            String assetCode,
            String equipmentName,
            UUID borrowerAccountId,
            String borrowerName,
            String purpose,
            LocalDate expectedReturnDate,
            BorrowStatus status,
            String statusLabel,
            String approverName,
            String reviewComment,
            Instant reviewedAt,
            Instant checkedOutAt,
            Instant returnedAt,
            ReturnCondition returnCondition,
            String returnNote,
            boolean createdByAgent,
            boolean overdue,
            Instant createdAt
    ) { }

    public record MaintenanceCreateRequest(
            @NotNull UUID equipmentId,
            @NotBlank @Size(max = 180) String title,
            @NotBlank @Size(max = 4000) String faultDescription,
            MaintenanceUrgency urgency,
            @Size(max = 4000) String aiDiagnosis
    ) { }

    public record MaintenanceReviewRequest(
            boolean approved,
            @Size(max = 500) String comment,
            String assigneeUsername
    ) { }

    public record MaintenanceResolveRequest(
            @NotBlank @Size(max = 2000) String resolutionNote,
            UUID consumableId,
            Integer consumableQuantity
    ) { }

    public record MaintenanceCloseRequest(
            @Size(max = 1000) String note
    ) { }

    public record MaintenanceView(
            UUID id,
            String ticketNo,
            UUID equipmentId,
            String assetCode,
            String equipmentName,
            UUID reporterAccountId,
            String reporterName,
            String title,
            String faultDescription,
            MaintenanceUrgency urgency,
            String urgencyLabel,
            MaintenanceStatus status,
            String statusLabel,
            String aiDiagnosis,
            boolean createdByAgent,
            String assigneeName,
            String resolutionNote,
            String reviewedByName,
            Instant reviewedAt,
            Instant resolvedAt,
            Instant closedAt,
            Instant createdAt
    ) { }

    public record ConsumableRequest(
            @NotBlank @Size(max = 64) String itemCode,
            @NotBlank @Size(max = 160) String name,
            @Size(max = 160) String specification,
            @NotBlank @Size(max = 64) String category,
            @NotBlank @Size(max = 32) String unit,
            @Min(0) int quantity,
            @Min(0) int safetyStock,
            @NotBlank @Size(max = 160) String location,
            @Size(max = 500) String notes
    ) { }

    public record ConsumableStockAdjustRequest(
            @NotNull StockLogType logType,
            @Min(1) int quantity,
            @NotBlank @Size(max = 500) String reason,
            UUID relatedTicketId
    ) { }

    public record ConsumableView(
            UUID id,
            String itemCode,
            String name,
            String specification,
            String category,
            String unit,
            int quantity,
            int safetyStock,
            boolean lowStock,
            String location,
            String notes,
            Instant updatedAt
    ) { }

    public record StockLogView(
            UUID id,
            UUID consumableId,
            String itemCode,
            String consumableName,
            StockLogType logType,
            String logTypeLabel,
            int deltaQuantity,
            int balanceAfter,
            UUID relatedTicketId,
            String reason,
            String operatorName,
            Instant createdAt
    ) { }

    public record OperationLogView(
            UUID id,
            String targetType,
            UUID targetId,
            String action,
            String detail,
            String operatorName,
            Instant createdAt
    ) { }

    public record EquipmentDetailView(
            EquipmentView equipment,
            List<BorrowView> recentBorrows,
            List<MaintenanceView> recentTickets,
            List<OperationLogView> operationLogs
    ) { }

    public record EquipmentRankItem(
            UUID equipmentId,
            String assetCode,
            String name,
            long borrowCount
    ) { }

    public record StatsView(
            long totalEquipments,
            long availableEquipments,
            long borrowedEquipments,
            long maintenanceEquipments,
            long scrappedEquipments,
            long pendingBorrowCount,
            long activeBorrowCount,
            long overdueBorrowCount,
            long pendingReviewTicketCount,
            long openTicketCount,
            long closedTicketCount,
            double ticketCompletionRate,
            long totalConsumables,
            long lowStockConsumables,
            Map<String, Long> categoryCounts,
            List<EquipmentRankItem> topBorrowedEquipments,
            List<ConsumableView> lowStockItems
    ) { }
}
