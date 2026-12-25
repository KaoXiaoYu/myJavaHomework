package cn.openlims.platform.equipment.controller;

import cn.openlims.platform.common.api.ApiResponse;
import cn.openlims.platform.equipment.api.EquipmentModels;
import cn.openlims.platform.equipment.model.EquipmentEnums.EquipmentCategory;
import cn.openlims.platform.equipment.model.EquipmentEnums.EquipmentStatus;
import cn.openlims.platform.equipment.service.EquipmentService;
import jakarta.validation.Valid;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/equipment")
public class EquipmentController {

    private final EquipmentService service;

    public EquipmentController(EquipmentService service) {
        this.service = service;
    }

    @GetMapping
    public ApiResponse<List<EquipmentModels.EquipmentView>> list(
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) EquipmentStatus status,
            @RequestParam(required = false) EquipmentCategory category
    ) {
        return ApiResponse.ok(service.listEquipments(keyword, status, category));
    }

    @GetMapping("/{equipmentId}")
    public ApiResponse<EquipmentModels.EquipmentDetailView> detail(Authentication authentication, @PathVariable UUID equipmentId) {
        return ApiResponse.ok(service.getEquipmentDetail(authentication, equipmentId));
    }

    @GetMapping("/stats")
    public ApiResponse<EquipmentModels.StatsView> stats() {
        return ApiResponse.ok(service.stats());
    }

    @GetMapping("/borrows")
    public ApiResponse<List<EquipmentModels.BorrowView>> borrows(
            Authentication authentication,
            @RequestParam(defaultValue = "false") boolean all
    ) {
        return ApiResponse.ok(service.listBorrows(authentication, all));
    }

    @PostMapping("/borrows")
    public ApiResponse<EquipmentModels.BorrowView> createBorrow(
            Authentication authentication,
            @Valid @RequestBody EquipmentModels.BorrowCreateRequest request
    ) {
        return ApiResponse.ok(service.createBorrow(authentication, request));
    }

    @PostMapping("/borrows/{borrowId}/cancel")
    public ApiResponse<EquipmentModels.BorrowView> cancelBorrow(
            Authentication authentication,
            @PathVariable UUID borrowId
    ) {
        return ApiResponse.ok(service.cancelOwnBorrow(authentication, borrowId));
    }

    @GetMapping("/tickets")
    public ApiResponse<List<EquipmentModels.MaintenanceView>> tickets(
            Authentication authentication,
            @RequestParam(defaultValue = "false") boolean all
    ) {
        return ApiResponse.ok(service.listTickets(authentication, all));
    }

    @PostMapping("/tickets")
    public ApiResponse<EquipmentModels.MaintenanceView> createTicket(
            Authentication authentication,
            @Valid @RequestBody EquipmentModels.MaintenanceCreateRequest request
    ) {
        return ApiResponse.ok(service.createTicket(authentication, request));
    }

    @GetMapping("/consumables")
    public ApiResponse<List<EquipmentModels.ConsumableView>> consumables(
            @RequestParam(required = false) String keyword,
            @RequestParam(defaultValue = "false") boolean lowStockOnly
    ) {
        return ApiResponse.ok(service.listConsumables(keyword, lowStockOnly));
    }

    @GetMapping("/consumables/logs")
    public ApiResponse<List<EquipmentModels.StockLogView>> stockLogs(
            @RequestParam(required = false) UUID consumableId
    ) {
        return ApiResponse.ok(service.listStockLogs(consumableId));
    }
}
