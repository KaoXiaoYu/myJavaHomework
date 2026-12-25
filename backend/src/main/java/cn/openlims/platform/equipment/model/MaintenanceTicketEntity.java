package cn.openlims.platform.equipment.model;

import cn.openlims.platform.equipment.model.EquipmentEnums.MaintenanceStatus;
import cn.openlims.platform.equipment.model.EquipmentEnums.MaintenanceUrgency;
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
@Table(name = "equipment_maintenance_tickets")
public class MaintenanceTicketEntity {

    @Id
    private UUID id;

    @Column(name = "ticket_no", nullable = false, unique = true, length = 40)
    private String ticketNo;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "equipment_id", nullable = false)
    private EquipmentEntity equipment;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "reporter_account_id", nullable = false)
    private AccountEntity reporter;

    @Column(name = "reporter_name", nullable = false, length = 80)
    private String reporterName;

    @Column(nullable = false, length = 180)
    private String title;

    @Column(name = "fault_description", nullable = false, columnDefinition = "TEXT")
    private String faultDescription;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    private MaintenanceUrgency urgency;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    private MaintenanceStatus status;

    @Column(name = "ai_diagnosis", columnDefinition = "TEXT")
    private String aiDiagnosis;

    @Column(name = "created_by_agent", nullable = false)
    private boolean createdByAgent;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "assignee_account_id")
    private AccountEntity assignee;

    @Column(name = "assignee_name", length = 80)
    private String assigneeName;

    @Column(name = "resolution_note", columnDefinition = "TEXT")
    private String resolutionNote;

    @Column(name = "reviewed_by_name", length = 80)
    private String reviewedByName;

    @Column(name = "reviewed_at")
    private Instant reviewedAt;

    @Column(name = "resolved_at")
    private Instant resolvedAt;

    @Column(name = "closed_at")
    private Instant closedAt;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected MaintenanceTicketEntity() { }

    public MaintenanceTicketEntity(
            String ticketNo,
            EquipmentEntity equipment,
            AccountEntity reporter,
            String reporterName,
            String title,
            String faultDescription,
            MaintenanceUrgency urgency,
            String aiDiagnosis,
            boolean createdByAgent
    ) {
        this.id = UUID.randomUUID();
        this.ticketNo = ticketNo;
        this.equipment = equipment;
        this.reporter = reporter;
        this.reporterName = reporterName;
        this.title = title;
        this.faultDescription = faultDescription;
        this.urgency = urgency == null ? MaintenanceUrgency.MEDIUM : urgency;
        // 智能体代建的工单进入待确认（审批留痕），人工直接报修进入待维修。
        this.status = createdByAgent ? MaintenanceStatus.PENDING_REVIEW : MaintenanceStatus.OPEN;
        this.aiDiagnosis = aiDiagnosis;
        this.createdByAgent = createdByAgent;
        Instant now = Instant.now();
        this.createdAt = now;
        this.updatedAt = now;
    }

    public void confirmReview(String reviewerName, AccountEntity assignee, String assigneeName) {
        this.status = assignee != null ? MaintenanceStatus.IN_PROGRESS : MaintenanceStatus.OPEN;
        this.reviewedByName = reviewerName;
        this.assignee = assignee;
        this.assigneeName = assigneeName;
        Instant now = Instant.now();
        this.reviewedAt = now;
        this.updatedAt = now;
    }

    public void reject(String reviewerName, String reason) {
        this.status = MaintenanceStatus.REJECTED;
        this.reviewedByName = reviewerName;
        this.resolutionNote = reason;
        Instant now = Instant.now();
        this.reviewedAt = now;
        this.updatedAt = now;
    }

    public void startRepair(AccountEntity assignee, String assigneeName) {
        this.status = MaintenanceStatus.IN_PROGRESS;
        this.assignee = assignee;
        this.assigneeName = assigneeName;
        this.updatedAt = Instant.now();
    }

    public void resolve(String resolutionNote) {
        this.status = MaintenanceStatus.RESOLVED;
        this.resolutionNote = resolutionNote;
        Instant now = Instant.now();
        this.resolvedAt = now;
        this.updatedAt = now;
    }

    public void close(String note) {
        this.status = MaintenanceStatus.CLOSED;
        if (note != null && !note.isBlank()) {
            this.resolutionNote = this.resolutionNote == null ? note : this.resolutionNote + "\n验收备注：" + note;
        }
        Instant now = Instant.now();
        this.closedAt = now;
        this.updatedAt = now;
    }

    public UUID getId() { return id; }
    public String getTicketNo() { return ticketNo; }
    public EquipmentEntity getEquipment() { return equipment; }
    public AccountEntity getReporter() { return reporter; }
    public String getReporterName() { return reporterName; }
    public String getTitle() { return title; }
    public String getFaultDescription() { return faultDescription; }
    public MaintenanceUrgency getUrgency() { return urgency; }
    public MaintenanceStatus getStatus() { return status; }
    public String getAiDiagnosis() { return aiDiagnosis; }
    public boolean isCreatedByAgent() { return createdByAgent; }
    public AccountEntity getAssignee() { return assignee; }
    public String getAssigneeName() { return assigneeName; }
    public String getResolutionNote() { return resolutionNote; }
    public String getReviewedByName() { return reviewedByName; }
    public Instant getReviewedAt() { return reviewedAt; }
    public Instant getResolvedAt() { return resolvedAt; }
    public Instant getClosedAt() { return closedAt; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
