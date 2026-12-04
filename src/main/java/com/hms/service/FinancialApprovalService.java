package com.hms.service;

import com.hms.exception.ValidationException;
import com.hms.model.*;
import com.hms.repository.AuditRepository;
import com.hms.repository.FinancialApprovalRepository;
import com.hms.repository.InvoiceRepository;
import com.hms.security.Permission;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;

public class FinancialApprovalService {

    private final FinancialApprovalRepository approvalRepository;
    private final InvoiceRepository invoiceRepository;
    private final AuthService authService;
    private final AuditRepository auditRepository;

    public FinancialApprovalService(
            FinancialApprovalRepository approvalRepository,
            InvoiceRepository invoiceRepository,
            AuthService authService,
            AuditRepository auditRepository) {
        this.approvalRepository = approvalRepository;
        this.invoiceRepository = invoiceRepository;
        this.authService = authService;
        this.auditRepository = auditRepository;
    }

    public FinancialApprovalRequest requestPercentageDiscount(String invoiceNo, BigDecimal percent, String reason) {
        User actor = requirePermissionIfConfigured(Permission.REQUEST_FINANCIAL_ADJUSTMENT);
        validateReason(reason);
        if (percent == null || percent.signum() <= 0 || percent.compareTo(new BigDecimal("100.00")) > 0) {
            throw new ValidationException("Discount percentage must be between 0.01 and 100.00.");
        }
        Invoice inv = invoiceRepository.findByNumber(invoiceNo);
        if (inv.getStatus() == InvoiceStatus.CANCELLED || inv.getStatus() == InvoiceStatus.DRAFT) {
            throw new ValidationException("Cannot request discount on a " + inv.getStatus() + " invoice.");
        }

        BigDecimal discountAmount = inv.getSubtotal()
                .multiply(percent)
                .divide(new BigDecimal("100"), 2, RoundingMode.HALF_UP);

        DiscountPolicy policy = approvalRepository.findDefaultPolicy(actor == null ? 1 : actor.getBranchId())
                .orElse(new DiscountPolicy());
        if (percent.compareTo(policy.getMaxApprovalPercent()) > 0
                || discountAmount.compareTo(policy.getMaxFixedAmount()) > 0) {
            throw new ValidationException("Requested discount exceeds configured maximum approval policy ("
                    + policy.getMaxApprovalPercent() + "% / INR " + policy.getMaxFixedAmount() + ").");
        }
        if (discountAmount.compareTo(inv.getBalanceDue()) > 0) {
            throw new ValidationException("Discount amount exceeds remaining invoice balance INR " + inv.getBalanceDue());
        }

        FinancialApprovalRequest req = new FinancialApprovalRequest();
        req.setBranchId(actor == null ? 1 : actor.getBranchId());
        req.setRequestType(ApprovalRequestType.DISCOUNT);
        req.setInvoiceId(inv.getInvoiceId());
        req.setRequestedAmount(discountAmount);
        req.setDiscountPercent(percent.setScale(2, RoundingMode.HALF_UP));
        req.setTargetSnapshotAmount(inv.getTotalAmount());
        req.setReason(reason.trim());
        req.setRequestedBy(actor == null ? 1 : actor.getUserId());
        return approvalRepository.createRequest(req, actor, AuditAction.DISCOUNT_REQUESTED, auditRepository);
    }

    public FinancialApprovalRequest requestFixedDiscount(String invoiceNo, BigDecimal amount, String reason) {
        User actor = requirePermissionIfConfigured(Permission.REQUEST_FINANCIAL_ADJUSTMENT);
        validateReason(reason);
        BigDecimal safeAmount = BillingRules.money(amount);
        if (safeAmount.signum() <= 0) {
            throw new ValidationException("Discount amount must be positive.");
        }
        Invoice inv = invoiceRepository.findByNumber(invoiceNo);
        if (safeAmount.compareTo(inv.getBalanceDue()) > 0) {
            throw new ValidationException("Discount exceeds remaining invoice balance INR " + inv.getBalanceDue());
        }
        DiscountPolicy policy = approvalRepository.findDefaultPolicy(actor == null ? 1 : actor.getBranchId())
                .orElse(new DiscountPolicy());
        if (safeAmount.compareTo(policy.getMaxFixedAmount()) > 0) {
            throw new ValidationException("Discount exceeds configured policy max fixed amount INR " + policy.getMaxFixedAmount());
        }

        FinancialApprovalRequest req = new FinancialApprovalRequest();
        req.setBranchId(actor == null ? 1 : actor.getBranchId());
        req.setRequestType(ApprovalRequestType.DISCOUNT);
        req.setInvoiceId(inv.getInvoiceId());
        req.setRequestedAmount(safeAmount);
        req.setTargetSnapshotAmount(inv.getTotalAmount());
        req.setReason(reason.trim());
        req.setRequestedBy(actor == null ? 1 : actor.getUserId());
        return approvalRepository.createRequest(req, actor, AuditAction.DISCOUNT_REQUESTED, auditRepository);
    }

    public FinancialApprovalRequest requestRefund(String invoiceNo, int paymentId, BigDecimal amount, String reason) {
        User actor = requirePermissionIfConfigured(Permission.REQUEST_FINANCIAL_ADJUSTMENT);
        validateReason(reason);
        BigDecimal safeAmount = BillingRules.money(amount);
        if (safeAmount.signum() <= 0) {
            throw new ValidationException("Refund amount must be positive.");
        }
        Invoice inv = invoiceRepository.findByNumber(invoiceNo);
        PaymentRecord targetPayment = invoiceRepository.findPaymentsByInvoice(inv.getInvoiceId()).stream()
                .filter(p -> p.getPaymentId() == paymentId)
                .findFirst()
                .orElseThrow(() -> new ValidationException("Payment ID " + paymentId + " not found for invoice " + invoiceNo));
        if (safeAmount.compareTo(targetPayment.getAmount()) > 0) {
            throw new ValidationException("Refund cannot exceed original payment amount INR " + targetPayment.getAmount());
        }

        FinancialApprovalRequest req = new FinancialApprovalRequest();
        req.setBranchId(actor == null ? 1 : actor.getBranchId());
        req.setRequestType(ApprovalRequestType.REFUND);
        req.setInvoiceId(inv.getInvoiceId());
        req.setPaymentId(paymentId);
        req.setRequestedAmount(safeAmount);
        req.setTargetSnapshotAmount(inv.getTotalAmount());
        req.setReason(reason.trim());
        req.setRequestedBy(actor == null ? 1 : actor.getUserId());
        return approvalRepository.createRequest(req, actor, AuditAction.REFUND_REQUESTED, auditRepository);
    }

    public FinancialApprovalRequest requestInvoiceCancellation(String invoiceNo, String reason) {
        User actor = requirePermissionIfConfigured(Permission.REQUEST_FINANCIAL_ADJUSTMENT);
        validateReason(reason);
        Invoice inv = invoiceRepository.findByNumber(invoiceNo);
        if (inv.getStatus() == InvoiceStatus.CANCELLED) {
            throw new ValidationException("Invoice is already cancelled.");
        }
        if (inv.getPaidAmount().signum() > 0) {
            throw new ValidationException("Paid invoices cannot be cancelled; request a refund first.");
        }

        FinancialApprovalRequest req = new FinancialApprovalRequest();
        req.setBranchId(actor == null ? 1 : actor.getBranchId());
        req.setRequestType(ApprovalRequestType.INVOICE_CANCELLATION);
        req.setInvoiceId(inv.getInvoiceId());
        req.setRequestedAmount(inv.getTotalAmount());
        req.setTargetSnapshotAmount(inv.getTotalAmount());
        req.setReason(reason.trim());
        req.setRequestedBy(actor == null ? 1 : actor.getUserId());
        return approvalRepository.createRequest(req, actor, AuditAction.INVOICE_CANCELLATION_REQUESTED, auditRepository);
    }

    public FinancialApprovalRequest requestCreditNoteAdjustment(String invoiceNo, BigDecimal amount, String reason) {
        User actor = requirePermissionIfConfigured(Permission.REQUEST_FINANCIAL_ADJUSTMENT);
        validateReason(reason);
        BigDecimal safeAmount = BillingRules.money(amount);
        if (safeAmount.signum() <= 0) {
            throw new ValidationException("Adjustment amount must be positive.");
        }
        Invoice inv = invoiceRepository.findByNumber(invoiceNo);
        if (safeAmount.compareTo(inv.getBalanceDue()) > 0) {
            throw new ValidationException("Credit note cannot exceed remaining balance INR " + inv.getBalanceDue());
        }

        FinancialApprovalRequest req = new FinancialApprovalRequest();
        req.setBranchId(actor == null ? 1 : actor.getBranchId());
        req.setRequestType(ApprovalRequestType.FINANCIAL_ADJUSTMENT);
        req.setInvoiceId(inv.getInvoiceId());
        req.setRequestedAmount(safeAmount);
        req.setTargetSnapshotAmount(inv.getTotalAmount());
        req.setReason(reason.trim());
        req.setRequestedBy(actor == null ? 1 : actor.getUserId());
        return approvalRepository.createRequest(req, actor, AuditAction.FINANCIAL_ADJUSTMENT_REQUESTED, auditRepository);
    }

    public FinancialApprovalRequest approveRequest(int requestId, String notes) {
        User approver = requirePermissionIfConfigured(Permission.APPROVE_FINANCIAL_ADJUSTMENT);
        int branchId = approver == null ? 1 : approver.getBranchId();
        return approvalRepository.decideRequest(branchId, requestId, approver, true, notes, auditRepository);
    }

    public FinancialApprovalRequest rejectRequest(int requestId, String notes) {
        User approver = requirePermissionIfConfigured(Permission.APPROVE_FINANCIAL_ADJUSTMENT);
        int branchId = approver == null ? 1 : approver.getBranchId();
        return approvalRepository.decideRequest(branchId, requestId, approver, false, notes, auditRepository);
    }

    public FinancialApprovalRequest executeRequest(int requestId, String externalRef) {
        User executor = requirePermissionIfConfigured(Permission.EXECUTE_FINANCIAL_ADJUSTMENT);
        int branchId = executor == null ? 1 : executor.getBranchId();
        return approvalRepository.executeApprovedRequest(branchId, requestId, executor, externalRef, auditRepository);
    }

    public List<FinancialApprovalRequest> getPendingRequests() {
        User actor = requirePermissionIfConfigured(Permission.APPROVE_FINANCIAL_ADJUSTMENT);
        return approvalRepository.findPending(actor == null ? 1 : actor.getBranchId());
    }

    public List<FinancialApprovalRequest> getMyRequests() {
        User actor = requirePermissionIfConfigured(Permission.REQUEST_FINANCIAL_ADJUSTMENT);
        return approvalRepository.findByRequester(actor.getBranchId(), actor.getUserId());
    }

    public List<RefundRecord> getRefundHistory() {
        User actor = requirePermissionIfConfigured(Permission.VIEW_INVOICE);
        return approvalRepository.findRefundHistory(actor == null ? 1 : actor.getBranchId(), 50);
    }

    public List<CreditNote> getCreditNotes() {
        User actor = requirePermissionIfConfigured(Permission.VIEW_INVOICE);
        return approvalRepository.findCreditNotes(actor == null ? 1 : actor.getBranchId(), 50);
    }

    public List<DiscountPolicy> getAllPolicies() {
        User actor = requirePermissionIfConfigured(Permission.CONFIGURE_DISCOUNT_POLICY);
        return approvalRepository.findAllPolicies(actor == null ? 1 : actor.getBranchId());
    }

    public DiscountPolicy configureDiscountPolicy(
            String name, BigDecimal maxAutoPercent, BigDecimal maxApprovalPercent, BigDecimal maxFixedAmount, boolean allowWaiver) {
        User admin = requirePermissionIfConfigured(Permission.CONFIGURE_DISCOUNT_POLICY);
        if (name == null || name.isBlank()) throw new ValidationException("Policy name is required.");
        BigDecimal autoPct = BillingRules.money(maxAutoPercent);
        BigDecimal appPct = BillingRules.money(maxApprovalPercent);
        BigDecimal maxFixed = BillingRules.money(maxFixedAmount);
        if (autoPct.compareTo(appPct) > 0 || appPct.compareTo(new BigDecimal("100.00")) > 0) {
            throw new ValidationException("Invalid discount percentage thresholds.");
        }
        DiscountPolicy p = new DiscountPolicy();
        p.setBranchId(admin == null ? 1 : admin.getBranchId());
        p.setPolicyName(name.trim().toUpperCase(java.util.Locale.ROOT));
        p.setMaxAutoPercent(autoPct);
        p.setMaxApprovalPercent(appPct);
        p.setMaxFixedAmount(maxFixed);
        p.setAllowWaiver(allowWaiver);
        return approvalRepository.savePolicy(p, admin, auditRepository);
    }

    private void validateReason(String reason) {
        if (reason == null || reason.trim().length() < 3 || reason.trim().length() > 255) {
            throw new ValidationException("A documented reason (3-255 characters) is mandatory.");
        }
    }

    private User requirePermissionIfConfigured(Permission permission) {
        if (authService == null) return null;
        authService.requirePermission(permission);
        return authService.getCurrentUser();
    }
}
