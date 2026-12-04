package com.hms.service;

import com.hms.exception.ValidationException;
import com.hms.model.*;
import com.hms.repository.*;
import com.hms.security.LoginAttemptService;
import com.hms.security.Permission;
import com.hms.security.RolePermissionPolicy;
import com.hms.util.PdfReceiptGenerator;
import org.junit.jupiter.api.Test;
import org.mindrot.jbcrypt.BCrypt;

import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermission;
import java.sql.Connection;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

class Phase16FinancialApprovalsTest {

    private static class MemoryAuditRepo extends AuditRepository {
        final List<AuditLog> logs = new ArrayList<>();

        @Override
        public void insert(Integer branchId, Integer actorUserId, String actorUsername, String action,
                           String targetType, String targetId, AuditOutcome outcome, String details) {
            logs.add(new AuditLog(logs.size() + 1L, branchId, actorUserId, actorUsername,
                    action, targetType, targetId, outcome, details, OffsetDateTime.now(ZoneOffset.UTC)));
        }

        @Override
        public void insert(Connection conn, Integer branchId, Integer actorUserId, String actorUsername, String action,
                           String targetType, String targetId, AuditOutcome outcome, String details) {
            insert(branchId, actorUserId, actorUsername, action, targetType, targetId, outcome, details);
        }
    }

    private static class StubUserRepo extends UserRepository {
        final User user;

        StubUserRepo(Role role, int userId, String username) {
            user = new User();
            user.setUserId(userId);
            user.setBranchId(1);
            user.setUsername(username);
            user.setRole(role);
            user.setFullName(role.name() + " User");
            user.setActive(true);
            user.setMustChangePassword(false);
            user.setSessionVersion(1);
            user.setPasswordHash(BCrypt.hashpw("Secret123!", BCrypt.gensalt(4)));
        }

        @Override
        public Optional<User> findActiveByUsername(String username) {
            return Optional.of(user);
        }

        @Override
        public boolean recordLastLogin(int branchId, int userId, String expectedPasswordHash) {
            return true;
        }
    }

    private static AuthService loggedInAs(Role role, int userId, String username) {
        AuthService auth = new AuthService(
                new StubUserRepo(role, userId, username),
                new LoginAttemptService(),
                new AuditService(new MemoryAuditRepo()));
        auth.login(username, "Secret123!");
        return auth;
    }

    private static class StubInvoiceRepo extends InvoiceRepository {
        final Map<String, Invoice> byNo = new LinkedHashMap<>();
        final Map<Integer, List<PaymentRecord>> paymentsByInvoice = new LinkedHashMap<>();

        @Override
        public Invoice findByNumber(String number) {
            Invoice inv = byNo.get(number);
            if (inv == null) throw new com.hms.exception.ResourceNotFoundException("Invoice not found: " + number);
            return inv;
        }

        @Override
        public List<PaymentRecord> findPaymentsByInvoice(int invoiceId) {
            return paymentsByInvoice.getOrDefault(invoiceId, List.of());
        }
    }

    private static class MemoryApprovalRepo extends FinancialApprovalRepository {
        DiscountPolicy policy = new DiscountPolicy();
        final Map<Integer, FinancialApprovalRequest> requests = new LinkedHashMap<>();
        final List<RefundRecord> refunds = new ArrayList<>();
        final List<CreditNote> creditNotes = new ArrayList<>();
        final StubInvoiceRepo invoiceRepo;
        int nextReqId = 1;

        MemoryApprovalRepo(StubInvoiceRepo invoiceRepo) {
            this.invoiceRepo = invoiceRepo;
            policy.setPolicyId(1);
            policy.setPolicyName("DEFAULT_CONSERVATIVE");
            policy.setMaxAutoPercent(new BigDecimal("5.00"));
            policy.setMaxApprovalPercent(new BigDecimal("20.00"));
            policy.setMaxFixedAmount(new BigDecimal("5000.00"));
            policy.setAllowWaiver(true);
        }

        @Override
        public Optional<DiscountPolicy> findDefaultPolicy(int branchId) {
            return Optional.of(policy);
        }

        @Override
        public List<DiscountPolicy> findAllPolicies(int branchId) {
            return List.of(policy);
        }

        @Override
        public DiscountPolicy savePolicy(DiscountPolicy p, User admin, AuditRepository auditRepo) {
            this.policy = p;
            if (auditRepo != null && admin != null) {
                auditRepo.insert(1, admin.getUserId(), admin.getUsername(),
                        AuditAction.FINANCIAL_ADJUSTMENT_REQUESTED.name(), "DISCOUNT_POLICY",
                        p.getPolicyName(), AuditOutcome.SUCCESS, "updated");
            }
            return p;
        }

        @Override
        public FinancialApprovalRequest createRequest(
                FinancialApprovalRequest req, User actor, AuditAction auditAction, AuditRepository auditRepo) {
            req.setRequestId(nextReqId++);
            req.setRequestedAt(OffsetDateTime.now(ZoneOffset.UTC));
            if (req.getExpiresAt() == null) {
                req.setExpiresAt(OffsetDateTime.now(ZoneOffset.UTC).plusHours(24));
            }
            req.setStatus(ApprovalStatus.PENDING);
            requests.put(req.getRequestId(), req);
            return req;
        }

        @Override
        public FinancialApprovalRequest decideRequest(
                int branchId, int requestId, User approver, boolean approve, String notes, AuditRepository auditRepo) {
            FinancialApprovalRequest r = requests.get(requestId);
            if (r == null) throw new ValidationException("Request not found.");
            if (r.getStatus() != ApprovalStatus.PENDING) {
                throw new ValidationException("Only PENDING requests can be decided (current: " + r.getStatus() + ").");
            }
            if (r.getExpiresAt() != null && r.getExpiresAt().isBefore(OffsetDateTime.now(ZoneOffset.UTC))) {
                r.setStatus(ApprovalStatus.EXPIRED);
                throw new ValidationException("Financial approval request has expired.");
            }
            if (r.getRequestedBy() == approver.getUserId()) {
                throw new ValidationException("Maker-checker violation: requester cannot approve or reject their own request.");
            }
            r.setDecidedBy(approver.getUserId());
            r.setDecidedAt(OffsetDateTime.now(ZoneOffset.UTC));
            r.setDecisionNotes(notes);
            r.setStatus(approve ? ApprovalStatus.APPROVED : ApprovalStatus.REJECTED);
            r.setVersion(r.getVersion() + 1);
            return r;
        }

        @Override
        public FinancialApprovalRequest executeApprovedRequest(
                int branchId, int requestId, User executor, String externalRef, AuditRepository auditRepo) {
            FinancialApprovalRequest r = requests.get(requestId);
            if (r == null) throw new ValidationException("Request not found.");
            if (r.getStatus() != ApprovalStatus.APPROVED) {
                throw new ValidationException("Only APPROVED requests can be executed (current: " + r.getStatus() + ").");
            }
            if (r.getExpiresAt() != null && r.getExpiresAt().isBefore(OffsetDateTime.now(ZoneOffset.UTC))) {
                r.setStatus(ApprovalStatus.EXPIRED);
                throw new ValidationException("Approved request has expired before execution.");
            }
            Invoice inv = invoiceRepo.byNo.values().stream()
                    .filter(i -> i.getInvoiceId() == r.getInvoiceId())
                    .findFirst()
                    .orElseThrow();

            if (r.getRequestType() == ApprovalRequestType.REFUND) {
                PaymentRecord pay = invoiceRepo.findPaymentsByInvoice(inv.getInvoiceId()).stream()
                        .filter(p -> p.getPaymentId() == r.getPaymentId())
                        .findFirst()
                        .orElseThrow();
                BigDecimal alreadyRefunded = refunds.stream()
                        .filter(rf -> rf.getPaymentId() == pay.getPaymentId())
                        .map(RefundRecord::getRefundAmount)
                        .reduce(BigDecimal.ZERO, BigDecimal::add);
                if (alreadyRefunded.add(r.getRequestedAmount()).compareTo(pay.getAmount()) > 0) {
                    throw new ValidationException("Refund exceeds remaining refundable amount on payment.");
                }
                RefundRecord rf = new RefundRecord();
                rf.setRefundId(refunds.size() + 1);
                rf.setInvoiceId(inv.getInvoiceId());
                rf.setPaymentId(pay.getPaymentId());
                rf.setRefundNo("RFND-TEST-" + rf.getRefundId());
                rf.setRefundAmount(r.getRequestedAmount());
                rf.setRefundMode(pay.getPaymentMode());
                rf.setReason(r.getReason());
                refunds.add(rf);
            } else if (r.getRequestType() == ApprovalRequestType.INVOICE_CANCELLATION) {
                if (inv.getPaidAmount().signum() > 0) {
                    throw new ValidationException("Cannot cancel an invoice with recorded payments. Issue a refund first.");
                }
                inv.setStatus(InvoiceStatus.CANCELLED);
                inv.setCancelledBy(executor.getUserId());
                inv.setCancellationReason(r.getReason());
            } else if (r.getRequestType() == ApprovalRequestType.FINANCIAL_ADJUSTMENT) {
                inv.setCreditNoteAmount(inv.getCreditNoteAmount().add(r.getRequestedAmount()));
                CreditNote cn = new CreditNote();
                cn.setCreditNoteId(creditNotes.size() + 1);
                cn.setCreditNoteNo("CN-TEST-" + cn.getCreditNoteId());
                cn.setInvoiceId(inv.getInvoiceId());
                cn.setAmount(r.getRequestedAmount());
                cn.setReason(r.getReason());
                creditNotes.add(cn);
            } else if (r.getRequestType() == ApprovalRequestType.DISCOUNT) {
                inv.setDiscount(inv.getDiscount().add(r.getRequestedAmount()));
                inv.setTotalAmount(inv.getSubtotal().subtract(inv.getDiscount()).add(inv.getTaxAmount()));
            }
            r.setExecutedBy(executor.getUserId());
            r.setExecutedAt(OffsetDateTime.now(ZoneOffset.UTC));
            r.setStatus(ApprovalStatus.EXECUTED);
            r.setVersion(r.getVersion() + 1);
            return r;
        }
    }

    private static Invoice sampleInvoice(int id, String no, BigDecimal subtotal, BigDecimal paid) {
        Invoice inv = new Invoice();
        inv.setInvoiceId(id);
        inv.setInvoiceNo(no);
        inv.setBranchId(1);
        inv.setPatientId(1);
        inv.setSubtotal(subtotal);
        inv.setDiscount(BigDecimal.ZERO);
        inv.setWaivedAmount(BigDecimal.ZERO);
        inv.setCreditNoteAmount(BigDecimal.ZERO);
        inv.setTaxAmount(BigDecimal.ZERO);
        inv.setTotalAmount(subtotal);
        inv.setPaidAmount(paid);
        inv.setStatus(paid.compareTo(subtotal) >= 0 ? InvoiceStatus.PAID
                : paid.signum() > 0 ? InvoiceStatus.PARTIAL : InvoiceStatus.UNPAID);
        inv.setCreatedAt(LocalDateTime.now());
        return inv;
    }

    @Test
    void rbacEnforcesPhase16PermissionsStrictly() {
        assertTrue(RolePermissionPolicy.hasPermission(Role.ADMIN, Permission.APPROVE_FINANCIAL_ADJUSTMENT));
        assertTrue(RolePermissionPolicy.hasPermission(Role.ADMIN, Permission.CONFIGURE_DISCOUNT_POLICY));
        assertTrue(RolePermissionPolicy.hasPermission(Role.BILLING, Permission.REQUEST_FINANCIAL_ADJUSTMENT));
        assertTrue(RolePermissionPolicy.hasPermission(Role.BILLING, Permission.EXECUTE_FINANCIAL_ADJUSTMENT));
        assertFalse(RolePermissionPolicy.hasPermission(Role.BILLING, Permission.APPROVE_FINANCIAL_ADJUSTMENT));
        assertTrue(RolePermissionPolicy.hasPermission(Role.RECEPTION, Permission.REQUEST_FINANCIAL_ADJUSTMENT));
        assertFalse(RolePermissionPolicy.hasPermission(Role.RECEPTION, Permission.EXECUTE_FINANCIAL_ADJUSTMENT));
        assertFalse(RolePermissionPolicy.hasPermission(Role.RECEPTION, Permission.APPROVE_FINANCIAL_ADJUSTMENT));
        assertFalse(RolePermissionPolicy.hasPermission(Role.DOCTOR, Permission.REQUEST_FINANCIAL_ADJUSTMENT));
        assertFalse(RolePermissionPolicy.hasPermission(Role.PHARMACIST, Permission.REQUEST_FINANCIAL_ADJUSTMENT));
    }

    @Test
    void discountPolicyBoundsAndCancelledInvoiceGuardsWork() {
        StubInvoiceRepo invRepo = new StubInvoiceRepo();
        Invoice unpaid = sampleInvoice(1, "INV-101", new BigDecimal("1000.00"), BigDecimal.ZERO);
        Invoice cancelled = sampleInvoice(2, "INV-102", new BigDecimal("1000.00"), BigDecimal.ZERO);
        cancelled.setStatus(InvoiceStatus.CANCELLED);
        invRepo.byNo.put("INV-101", unpaid);
        invRepo.byNo.put("INV-102", cancelled);

        MemoryApprovalRepo appRepo = new MemoryApprovalRepo(invRepo);
        FinancialApprovalService billingSvc = new FinancialApprovalService(
                appRepo, invRepo, loggedInAs(Role.BILLING, 20, "billing1"), new MemoryAuditRepo());

        // Within policy (10% of 1000 = 100)
        FinancialApprovalRequest req = billingSvc.requestPercentageDiscount("INV-101", new BigDecimal("10.00"), "Senior citizen concession");
        assertEquals(new BigDecimal("100.00"), req.getRequestedAmount());
        assertEquals(ApprovalStatus.PENDING, req.getStatus());

        // Exceeds policy (25% > 20%)
        assertThrows(ValidationException.class,
                () -> billingSvc.requestPercentageDiscount("INV-101", new BigDecimal("25.00"), "Too high"));

        // Exceeds fixed max (6000 > 5000)
        assertThrows(ValidationException.class,
                () -> billingSvc.requestFixedDiscount("INV-101", new BigDecimal("6000.00"), "Over limit"));

        // Cancelled invoice cannot receive discount request
        assertThrows(ValidationException.class,
                () -> billingSvc.requestPercentageDiscount("INV-102", new BigDecimal("5.00"), "Cancelled inv"));

        // Missing/short reason rejected
        assertThrows(ValidationException.class,
                () -> billingSvc.requestPercentageDiscount("INV-101", new BigDecimal("5.00"), "no"));
    }

    @Test
    void makerCheckerPreventsSelfApprovalAndDuplicateExecution() {
        StubInvoiceRepo invRepo = new StubInvoiceRepo();
        invRepo.byNo.put("INV-201", sampleInvoice(10, "INV-201", new BigDecimal("2000.00"), BigDecimal.ZERO));
        MemoryApprovalRepo appRepo = new MemoryApprovalRepo(invRepo);
        MemoryAuditRepo auditRepo = new MemoryAuditRepo();

        // Admin #1 requests discount
        FinancialApprovalService requesterAdminSvc = new FinancialApprovalService(
                appRepo, invRepo, loggedInAs(Role.ADMIN, 1, "admin1"), auditRepo);
        FinancialApprovalRequest req = requesterAdminSvc.requestFixedDiscount(
                "INV-201", new BigDecimal("200.00"), "Staff family discount");

        // Same Admin #1 cannot approve own request
        assertThrows(ValidationException.class, () -> requesterAdminSvc.approveRequest(req.getRequestId(), "Self OK"));

        // Different Admin #2 approves
        FinancialApprovalService approverAdminSvc = new FinancialApprovalService(
                appRepo, invRepo, loggedInAs(Role.ADMIN, 2, "admin2"), auditRepo);
        FinancialApprovalRequest approved = approverAdminSvc.approveRequest(req.getRequestId(), "Verified");
        assertEquals(ApprovalStatus.APPROVED, approved.getStatus());

        // Billing executes approved request once
        FinancialApprovalService billingSvc = new FinancialApprovalService(
                appRepo, invRepo, loggedInAs(Role.BILLING, 30, "billing1"), auditRepo);
        FinancialApprovalRequest executed = billingSvc.executeRequest(req.getRequestId(), null);
        assertEquals(ApprovalStatus.EXECUTED, executed.getStatus());
        assertEquals(new BigDecimal("1800.00"), invRepo.byNo.get("INV-201").getTotalAmount());

        // Duplicate execution blocked
        assertThrows(ValidationException.class, () -> billingSvc.executeRequest(req.getRequestId(), null));
    }

    @Test
    void expiredAndRejectedRequestsCannotBeExecuted() {
        StubInvoiceRepo invRepo = new StubInvoiceRepo();
        invRepo.byNo.put("INV-301", sampleInvoice(20, "INV-301", new BigDecimal("1000.00"), BigDecimal.ZERO));
        MemoryApprovalRepo appRepo = new MemoryApprovalRepo(invRepo);

        FinancialApprovalService billingSvc = new FinancialApprovalService(
                appRepo, invRepo, loggedInAs(Role.BILLING, 20, "billing1"), new MemoryAuditRepo());
        FinancialApprovalService adminSvc = new FinancialApprovalService(
                appRepo, invRepo, loggedInAs(Role.ADMIN, 1, "admin1"), new MemoryAuditRepo());

        FinancialApprovalRequest req1 = billingSvc.requestFixedDiscount("INV-301", new BigDecimal("100.00"), "Discount A");
        adminSvc.rejectRequest(req1.getRequestId(), "Not eligible");
        assertEquals(ApprovalStatus.REJECTED, req1.getStatus());
        assertThrows(ValidationException.class, () -> billingSvc.executeRequest(req1.getRequestId(), null));

        FinancialApprovalRequest req2 = billingSvc.requestFixedDiscount("INV-301", new BigDecimal("100.00"), "Discount B");
        req2.setExpiresAt(OffsetDateTime.now(ZoneOffset.UTC).minusMinutes(5));
        assertThrows(ValidationException.class, () -> adminSvc.approveRequest(req2.getRequestId(), "Late"));
        assertEquals(ApprovalStatus.EXPIRED, req2.getStatus());
    }

    @Test
    void partialAndOverRefundValidationAndExecutionWork() {
        StubInvoiceRepo invRepo = new StubInvoiceRepo();
        Invoice inv = sampleInvoice(30, "INV-401", new BigDecimal("1000.00"), new BigDecimal("1000.00"));
        invRepo.byNo.put("INV-401", inv);
        PaymentRecord pay = new PaymentRecord();
        pay.setPaymentId(77);
        pay.setInvoiceId(30);
        pay.setReceiptNo("RCPT-77");
        pay.setAmount(new BigDecimal("1000.00"));
        pay.setPaymentMode(PaymentMode.UPI);
        invRepo.paymentsByInvoice.put(30, List.of(pay));

        MemoryApprovalRepo appRepo = new MemoryApprovalRepo(invRepo);
        FinancialApprovalService billingSvc = new FinancialApprovalService(
                appRepo, invRepo, loggedInAs(Role.BILLING, 20, "billing1"), new MemoryAuditRepo());
        FinancialApprovalService adminSvc = new FinancialApprovalService(
                appRepo, invRepo, loggedInAs(Role.ADMIN, 1, "admin1"), new MemoryAuditRepo());

        // Over-refund rejected immediately
        assertThrows(ValidationException.class,
                () -> billingSvc.requestRefund("INV-401", 77, new BigDecimal("1200.00"), "Too much"));

        // Partial refund 400
        FinancialApprovalRequest r1 = billingSvc.requestRefund("INV-401", 77, new BigDecimal("400.00"), "Test cancelled");
        adminSvc.approveRequest(r1.getRequestId(), "Approved");
        billingSvc.executeRequest(r1.getRequestId(), "UPI-REF-1");
        assertEquals(1, appRepo.refunds.size());

        // Second refund of 700 (400 + 700 > 1000) approved then blocked at execution
        FinancialApprovalRequest r2 = billingSvc.requestRefund("INV-401", 77, new BigDecimal("700.00"), "Second refund");
        adminSvc.approveRequest(r2.getRequestId(), "Approved");
        assertThrows(ValidationException.class, () -> billingSvc.executeRequest(r2.getRequestId(), "UPI-REF-2"));
    }

    @Test
    void cancellationBlocksPaidInvoicesAndZeroesBalanceDue() {
        StubInvoiceRepo invRepo = new StubInvoiceRepo();
        Invoice paid = sampleInvoice(40, "INV-501", new BigDecimal("500.00"), new BigDecimal("200.00"));
        Invoice unpaid = sampleInvoice(41, "INV-502", new BigDecimal("500.00"), BigDecimal.ZERO);
        invRepo.byNo.put("INV-501", paid);
        invRepo.byNo.put("INV-502", unpaid);

        MemoryApprovalRepo appRepo = new MemoryApprovalRepo(invRepo);
        FinancialApprovalService billingSvc = new FinancialApprovalService(
                appRepo, invRepo, loggedInAs(Role.BILLING, 20, "billing1"), new MemoryAuditRepo());
        FinancialApprovalService adminSvc = new FinancialApprovalService(
                appRepo, invRepo, loggedInAs(Role.ADMIN, 1, "admin1"), new MemoryAuditRepo());

        assertThrows(ValidationException.class,
                () -> billingSvc.requestInvoiceCancellation("INV-501", "Duplicate"));

        FinancialApprovalRequest cancelReq = billingSvc.requestInvoiceCancellation("INV-502", "Duplicate entry");
        adminSvc.approveRequest(cancelReq.getRequestId(), "OK");
        billingSvc.executeRequest(cancelReq.getRequestId(), null);

        assertEquals(InvoiceStatus.CANCELLED, unpaid.getStatus());
        assertEquals(0, BigDecimal.ZERO.compareTo(unpaid.getBalanceDue()));
    }

    @Test
    void creditNoteReducesInvoiceBalanceAndCashierShiftSeparatesCashVsUpiRefunds() {
        Invoice inv = sampleInvoice(50, "INV-601", new BigDecimal("1500.00"), new BigDecimal("500.00"));
        inv.setCreditNoteAmount(new BigDecimal("300.00"));
        assertEquals(0, new BigDecimal("700.00").compareTo(inv.getBalanceDue()));

        // Cashier shift reconciliation: opening 1000 + cashCollected 800 - cashRefunds 200 = 1600
        // UPI refund of 500 does not reduce physical drawer cash
        CashierShift shift = new CashierShift();
        shift.setOpeningCash(new BigDecimal("1000.00"));
        shift.setCashRefunds(new BigDecimal("200.00"));
        shift.setTotalRefunds(new BigDecimal("700.00"));
        BigDecimal cashCollected = new BigDecimal("800.00");
        BigDecimal expectedCash = shift.getOpeningCash().add(cashCollected).subtract(shift.getCashRefunds());
        assertEquals(0, new BigDecimal("1600.00").compareTo(expectedCash));

        // FinancialReportSummary net collections = collected - refunds
        FinancialReportSummary report = new FinancialReportSummary(
                new BigDecimal("5000.00"),
                new BigDecimal("200.00"),
                BigDecimal.ZERO,
                new BigDecimal("300.00"),
                new BigDecimal("500.00"),
                new BigDecimal("4500.00"),
                new BigDecimal("3000.00"),
                new BigDecimal("700.00"),
                new BigDecimal("2300.00"),
                new BigDecimal("1500.00"),
                Map.of("CASH", new BigDecimal("3000.00")),
                Map.of("CONSULTATION", new BigDecimal("5000.00")),
                Map.of("Cardiology", new BigDecimal("3000.00")),
                Map.of("CASH", new BigDecimal("200.00"), "UPI", new BigDecimal("500.00"))
        );
        assertEquals(0, new BigDecimal("2300.00").compareTo(report.netCollections()));
    }

    @Test
    void refundAndCreditNotePdfsGenerateWithRestrictivePermissions() throws Exception {
        Patient pt = new Patient();
        pt.setFullName("Test Patient");
        pt.setUhid("UHID-TEST-999");

        Invoice inv = sampleInvoice(60, "INV-PDF-TEST-16", new BigDecimal("1000.00"), new BigDecimal("500.00"));
        inv.setCreditNoteAmount(new BigDecimal("200.00"));

        RefundRecord rf = new RefundRecord();
        rf.setRefundNo("RFND-PDF-TEST-16");
        rf.setInvoiceId(60);
        rf.setPaymentId(9);
        rf.setRefundAmount(new BigDecimal("200.00"));
        rf.setRefundMode(PaymentMode.CASH);
        rf.setVerificationStatus("MANUALLY_VERIFIED");
        rf.setReason("Lab cancelled");

        CreditNote cn = new CreditNote();
        cn.setCreditNoteNo("CN-PDF-TEST-16");
        cn.setInvoiceId(60);
        cn.setAmount(new BigDecimal("200.00"));
        cn.setStatus("APPLIED");
        cn.setReason("Tariff adjustment");

        Path rfPdf = PdfReceiptGenerator.generateRefundReceiptPdf(rf, inv, pt);
        Path cnPdf = PdfReceiptGenerator.generateCreditNotePdf(cn, inv, pt);
        assertTrue(Files.exists(rfPdf) && Files.size(rfPdf) > 0);
        assertTrue(Files.exists(cnPdf) && Files.size(cnPdf) > 0);

        if (Files.getFileStore(rfPdf).supportsFileAttributeView("posix")) {
            Set<PosixFilePermission> perms = Files.getPosixFilePermissions(rfPdf);
            assertFalse(perms.contains(PosixFilePermission.OTHERS_READ));
            assertFalse(perms.contains(PosixFilePermission.GROUP_READ));
        }

        Files.deleteIfExists(rfPdf);
        Files.deleteIfExists(cnPdf);
    }
}
