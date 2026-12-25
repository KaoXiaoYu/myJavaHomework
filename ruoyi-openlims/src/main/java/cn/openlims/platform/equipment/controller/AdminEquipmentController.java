package cn.openlims.platform.equipment.controller;

import cn.openlims.platform.common.api.ApiResponse;
import cn.openlims.platform.equipment.api.EquipmentModels;
import cn.openlims.platform.equipment.service.EquipmentService;
import jakarta.validation.Valid;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/admin/equipment")
public class AdminEquipmentController {

    private final EquipmentService service;

    public AdminEquipmentController(EquipmentService service) {
        this.service = service;
    }

    @PostMapping
    public ApiResponse<EquipmentModels.EquipmentView> create(
            Authentication authentication,
            @Valid @RequestBody EquipmentModels.EquipmentRequest request
    ) {
        return ApiResponse.ok(service.createEquipment(authentication, request));
    }

    @PutMapping("/{equipmentId}")
    public ApiResponse<EquipmentModels.EquipmentView> update(
            Authentication authentication,
            @PathVariable UUID equipmentId,
            @Valid @RequestBody EquipmentModels.EquipmentRequest request
    ) {
        return ApiResponse.ok(service.updateEquipment(authentication, equipmentId, request));
    }

    @PostMapping("/{equipmentId}/scrap")
    public ApiResponse<EquipmentModels.EquipmentView> scrap(
            Authentication authentication,
            @PathVariable UUID equipmentId,
            @RequestBody(required = false) Map<String, String> body
    ) {
        return ApiResponse.ok(service.scrapEquipment(authentication, equipmentId, body == null ? null : body.get("reason")));
    }

    @PostMapping("/borrows/{borrowId}/review")
    public ApiResponse<EquipmentModels.BorrowView> reviewBorrow(
            Authentication authentication,
            @PathVariable UUID borrowId,
            @Valid @RequestBody EquipmentModels.BorrowReviewRequest request
    ) {
        return ApiResponse.ok(service.reviewBorrow(authentication, borrowId, request));
    }

    @PostMapping("/borrows/{borrowId}/checkout")
    public ApiResponse<EquipmentModels.BorrowView> checkoutBorrow(
            Authentication authentication,
            @PathVariable UUID borrowId
    ) {
        return ApiResponse.ok(service.checkoutBorrow(authentication, borrowId));
    }

    @PostMapping("/borrows/{borrowId}/return")
    public ApiResponse<EquipmentModels.BorrowView> returnBorrow(
            Authentication authentication,
            @PathVariable UUID borrowId,
            @Valid @RequestBody EquipmentModels.BorrowReturnRequest request
    ) {
        return ApiResponse.ok(service.returnBorrow(authentication, borrowId, request));
    }

    @PostMapping("/tickets/{ticketId}/review")
    public ApiResponse<EquipmentModels.MaintenanceView> reviewTicket(
            Authentication authentication,
            @PathVariable UUID ticketId,
            @Valid @RequestBody EquipmentModels.MaintenanceReviewRequest request
    ) {
        return ApiResponse.ok(service.reviewTicket(authentication, ticketId, request));
    }

    @PostMapping("/tickets/{ticketId}/start")
    public ApiResponse<EquipmentModels.MaintenanceView> startTicket(
            Authentication authentication,
            @PathVariable UUID ticketId,
            @RequestParam(required = false) String assigneeUsername
    ) {
        return ApiResponse.ok(service.startTicket(authentication, ticketId, assigneeUsername));
    }

    @PostMapping("/tickets/{ticketId}/resolve")
    public ApiResponse<EquipmentModels.MaintenanceView> resolveTicket(
            Authentication authentication,
            @PathVariable UUID ticketId,
            @Valid @RequestBody EquipmentModels.MaintenanceResolveRequest request
    ) {
        return ApiResponse.ok(service.resolveTicket(authentication, ticketId, request));
    }

    @PostMapping("/tickets/{ticketId}/close")
    public ApiResponse<EquipmentModels.MaintenanceView> closeTicket(
            Authentication authentication,
            @PathVariable UUID ticketId,
            @RequestBody(required = false) EquipmentModels.MaintenanceCloseRequest request
    ) {
        return ApiResponse.ok(service.closeTicket(authentication, ticketId, request));
    }

    @PostMapping("/consumables")
    public ApiResponse<EquipmentModels.ConsumableView> createConsumable(
            Authentication authentication,
            @Valid @RequestBody EquipmentModels.ConsumableRequest request
    ) {
        return ApiResponse.ok(service.createConsumable(authentication, request));
    }

    @PutMapping("/consumables/{consumableId}")
    public ApiResponse<EquipmentModels.ConsumableView> updateConsumable(
            Authentication authentication,
            @PathVariable UUID consumableId,
            @Valid @RequestBody EquipmentModels.ConsumableRequest request
    ) {
        return ApiResponse.ok(service.updateConsumable(authentication, consumableId, request));
    }

    @PostMapping("/consumables/{consumableId}/adjust")
    public ApiResponse<EquipmentModels.ConsumableView> adjustStock(
            Authentication authentication,
            @PathVariable UUID consumableId,
            @Valid @RequestBody EquipmentModels.ConsumableStockAdjustRequest request
    ) {
        return ApiResponse.ok(service.adjustStock(authentication, consumableId, request));
    }

    @GetMapping("/logs")
    public ApiResponse<List<EquipmentModels.OperationLogView>> logs() {
        return ApiResponse.ok(service.listOperationLogs());
    }
}
