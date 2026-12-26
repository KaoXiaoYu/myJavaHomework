package cn.openlims.platform.equipment.model;

import cn.openlims.platform.equipment.model.EquipmentEnums.BorrowStatus;
import cn.openlims.platform.equipment.model.EquipmentEnums.ReturnCondition;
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
import java.time.LocalDate;
import java.util.UUID;

@Entity
@Table(name = "equipment_borrow_requests")
public class EquipmentBorrowEntity {

    @Id
    private UUID id;

    @Column(name = "request_no", nullable = false, unique = true, length = 40)
    private String requestNo;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "equipment_id", nullable = false)
    private EquipmentEntity equipment;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "borrower_account_id", nullable = false)
    private AccountEntity borrower;

    @Column(name = "borrower_name", nullable = false, length = 80)
    private String borrowerName;

    @Column(nullable = false, length = 500)
    private String purpose;

    @Column(name = "expected_return_date", nullable = false)
    private LocalDate expectedReturnDate;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    private BorrowStatus status;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "approver_account_id")
    private AccountEntity approver;

    @Column(name = "approver_name", length = 80)
    private String approverName;

    @Column(name = "review_comment", length = 500)
    private String reviewComment;

    @Column(name = "reviewed_at")
    private Instant reviewedAt;

    @Column(name = "checked_out_at")
    private Instant checkedOutAt;

    @Column(name = "returned_at")
    private Instant returnedAt;

    @Enumerated(EnumType.STRING)
    @Column(name = "return_condition", length = 32)
    private ReturnCondition returnCondition;

    @Column(name = "return_note", length = 500)
    private String returnNote;

    @Column(name = "created_by_agent", nullable = false)
    private boolean createdByAgent;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected EquipmentBorrowEntity() { }

    public EquipmentBorrowEntity(
            String requestNo,
            EquipmentEntity equipment,
            AccountEntity borrower,
            String borrowerName,
            String purpose,
            LocalDate expectedReturnDate,
            boolean createdByAgent
    ) {
        this.id = UUID.randomUUID();
        this.requestNo = requestNo;
        this.equipment = equipment;
        this.borrower = borrower;
        this.borrowerName = borrowerName;
        this.purpose = purpose;
        this.expectedReturnDate = expectedReturnDate;
        this.status = BorrowStatus.SUBMITTED;
        this.createdByAgent = createdByAgent;
        Instant now = Instant.now();
        this.createdAt = now;
        this.updatedAt = now;
    }

    public void approve(AccountEntity approver, String approverName, String comment) {
        this.status = BorrowStatus.APPROVED;
        this.approver = approver;
        this.approverName = approverName;
        this.reviewComment = comment;
        Instant now = Instant.now();
        this.reviewedAt = now;
        this.updatedAt = now;
    }

    public void reject(AccountEntity approver, String approverName, String comment) {
        this.status = BorrowStatus.REJECTED;
        this.approver = approver;
        this.approverName = approverName;
        this.reviewComment = comment;
        Instant now = Instant.now();
        this.reviewedAt = now;
        this.updatedAt = now;
    }

    public void cancel() {
        this.status = BorrowStatus.CANCELLED;
        this.updatedAt = Instant.now();
    }

    public void checkOut() {
        this.status = BorrowStatus.BORROWED;
        Instant now = Instant.now();
        this.checkedOutAt = now;
        this.updatedAt = now;
    }

    public void markReturned(ReturnCondition condition, String note) {
        this.status = BorrowStatus.RETURNED;
        this.returnCondition = condition;
        this.returnNote = note;
        Instant now = Instant.now();
        this.returnedAt = now;
        this.updatedAt = now;
    }

    public UUID getId() { return id; }
    public String getRequestNo() { return requestNo; }
    public EquipmentEntity getEquipment() { return equipment; }
    public AccountEntity getBorrower() { return borrower; }
    public String getBorrowerName() { return borrowerName; }
    public String getPurpose() { return purpose; }
    public LocalDate getExpectedReturnDate() { return expectedReturnDate; }
    public BorrowStatus getStatus() { return status; }
    public AccountEntity getApprover() { return approver; }
    public String getApproverName() { return approverName; }
    public String getReviewComment() { return reviewComment; }
    public Instant getReviewedAt() { return reviewedAt; }
    public Instant getCheckedOutAt() { return checkedOutAt; }
    public Instant getReturnedAt() { return returnedAt; }
    public ReturnCondition getReturnCondition() { return returnCondition; }
    public String getReturnNote() { return returnNote; }
    public boolean isCreatedByAgent() { return createdByAgent; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
