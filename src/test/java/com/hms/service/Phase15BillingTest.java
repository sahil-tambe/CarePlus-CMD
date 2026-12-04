package com.hms.service;

import com.hms.exception.ValidationException;
import com.hms.model.*;
import com.hms.repository.AuditRepository;
import com.hms.repository.CashierShiftRepository;
import com.hms.repository.ServiceCatalogRepository;
import com.hms.repository.UserRepository;
import com.hms.security.LoginAttemptService;
import com.hms.security.Permission;
import com.hms.security.RolePermissionPolicy;
import com.hms.util.PdfReceiptGenerator;
import org.junit.jupiter.api.Test;
import org.mindrot.jbcrypt.BCrypt;

import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

class Phase15BillingTest {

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

        StubUserRepo(Role role, int userId) {
            user = new User();
            user.setUserId(userId);
            user.setBranchId(1);
            user.setUsername(role.name().toLowerCase(Locale.ROOT));
            user.setPasswordHash(BCrypt.hashpw("StrongPass!2026", BCrypt.gensalt(4)));
            user.setFullName("Test " + role.name());
            user.setRole(role);
            user.setActive(true);
            user.setMustChangePassword(false);
            user.setSessionVersion(1);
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

    private static class InMemoryServiceCatalogRepo extends ServiceCatalogRepository {
        final Map<Integer, HospitalService> store = new LinkedHashMap<>();
        int nextId = 1;

        @Override
        public List<HospitalService> findAll(int branchId, boolean activeOnly) {
            return store.values().stream().filter(s -> !activeOnly || s.isActive()).toList();
        }

        @Override
        public Optional<HospitalService> findById(int branchId, int serviceId) {
            return Optional.ofNullable(store.get(serviceId));
        }

        @Override
        public boolean existsCode(int branchId, String code, Integer excludeId) {
            return store.values().stream().anyMatch(s ->
                    (excludeId == null || s.getServiceId() != excludeId)
                            && s.getServiceCode().equalsIgnoreCase(code));
        }

        @Override
        public HospitalService create(HospitalService svc, User admin, AuditRepository auditRepo) {
            svc.setServiceId(nextId++);
            store.put(svc.getServiceId(), svc);
            return svc;
        }

        @Override
        public boolean updatePrice(int branchId, int serviceId, BigDecimal newPrice, BigDecimal taxRate,
                                   User admin, AuditRepository auditRepo) {
            HospitalService s = store.get(serviceId);
            if (s == null) return false;
            s.setStandardPrice(newPrice);
            s.setTaxRatePercent(taxRate);
            return true;
        }

        @Override
        public boolean updateStatus(int branchId, int serviceId, boolean active, User admin, AuditRepository auditRepo) {
            HospitalService s = store.get(serviceId);
            if (s == null) return false;
            s.setActive(active);
            return true;
        }
    }

    private static class InMemoryShiftRepo extends CashierShiftRepository {
        CashierShift activeShift;
        BigDecimal cashCollected = BigDecimal.ZERO;

        @Override
        public Optional<CashierShift> findOpenShift(int branchId, int cashierUserId) {
            return activeShift != null && "OPEN".equals(activeShift.getStatus())
                    && activeShift.getCashierUserId() == cashierUserId
                    ? Optional.of(activeShift) : Optional.empty();
        }

        @Override
        public Optional<CashierShift> findById(int branchId, int shiftId) {
            return activeShift != null && activeShift.getShiftId() == shiftId
                    ? Optional.of(activeShift) : Optional.empty();
        }

        @Override
        public CashierShift openShift(int branchId, User cashier, BigDecimal openingCash, AuditRepository auditRepo) {
            if (activeShift != null && "OPEN".equals(activeShift.getStatus())) {
                throw new ValidationException("You already have an open cashier shift.");
            }
            CashierShift s = new CashierShift();
            s.setShiftId(1);
            s.setBranchId(branchId);
            s.setCashierUserId(cashier.getUserId());
            s.setOpeningCash(openingCash);
            s.setStatus("OPEN");
            activeShift = s;
            return s;
        }

        @Override
        public CashierShift closeShift(int branchId, int shiftId, User actor, BigDecimal actualCash,
                                       String notes, AuditRepository auditRepo) {
            BigDecimal expected = activeShift.getOpeningCash().add(cashCollected);
            BigDecimal diff = actualCash.subtract(expected);
            activeShift.setExpectedCash(expected);
            activeShift.setActualCash(actualCash);
            activeShift.setCashDifference(diff);
            activeShift.setStatus("CLOSED");
            if (auditRepo != null) {
                auditRepo.insert(branchId, actor.getUserId(), actor.getUsername(),
                        AuditAction.CASHIER_SHIFT_CLOSED.name(), "SHIFT", String.valueOf(shiftId),
                        AuditOutcome.SUCCESS, "diff=" + diff);
                if (diff.signum() != 0) {
                    auditRepo.insert(branchId, actor.getUserId(), actor.getUsername(),
                            AuditAction.CASH_DISCREPANCY_RECORDED.name(), "SHIFT", String.valueOf(shiftId),
                            AuditOutcome.SUCCESS, "diff=" + diff);
                }
            }
            return activeShift;
        }
    }

    private AuthService loggedInAs(Role role, int userId, MemoryAuditRepo auditRepo) {
        AuthService auth = new AuthService(
                new StubUserRepo(role, userId),
                new LoginAttemptService(),
                new AuditService(auditRepo));
        auth.login(role.name().toLowerCase(Locale.ROOT), "StrongPass!2026");
        return auth;
    }

    @Test
    void serviceCatalogValidatesInputsEnforcesAdminAndPreventsDuplicateCodes() {
        MemoryAuditRepo audit = new MemoryAuditRepo();
        AuthService admin = loggedInAs(Role.ADMIN, 1, audit);
        InMemoryServiceCatalogRepo repo = new InMemoryServiceCatalogRepo();
        ServiceCatalogService service = new ServiceCatalogService(repo, admin, audit);

        HospitalService cbc = service.createService(
                "LAB-CBC", "Complete Blood Count", "LABORATORY", "Routine CBC",
                new BigDecimal("450.00"), BigDecimal.ZERO, null);
        assertEquals("LAB-CBC", cbc.getServiceCode());

        assertThrows(ValidationException.class, () -> service.createService(
                "lab-cbc", "Duplicate", "LABORATORY", null, new BigDecimal("100.00"), null, null));

        service.updateServicePrice(cbc.getServiceId(), new BigDecimal("500.00"), new BigDecimal("5.00"));
        assertEquals(new BigDecimal("500.00"), repo.findById(1, cbc.getServiceId()).orElseThrow().getStandardPrice());

        AuthService reception = loggedInAs(Role.RECEPTION, 2, audit);
        ServiceCatalogService receptionSvc = new ServiceCatalogService(repo, reception, audit);
        assertThrows(ValidationException.class, () -> receptionSvc.createService(
                "XRAY-1", "Chest X-Ray", "RADIOLOGY", null, new BigDecimal("600.00"), null, null));
    }

    @Test
    void multiItemRulesEnforceRoundingTaxAndRejectOverpayment() {
        InvoiceItem item1 = new InvoiceItem();
        item1.setItemType("CONSULTATION");
        item1.setDescription("OPD Consultation");
        item1.setQuantity(1);
        item1.setUnitPrice(new BigDecimal("500.00"));

        InvoiceItem item2 = new InvoiceItem();
        item2.setItemType("LAB");
        item2.setDescription("Blood Sugar");
        item2.setQuantity(2);
        item2.setUnitPrice(new BigDecimal("125.50"));

        BigDecimal subtotal = BillingRules.validate(
                List.of(item1, item2),
                new BigDecimal("50.00"),
                new BigDecimal("10.00"),
                BigDecimal.ZERO,
                new BigDecimal("711.00"),
                PaymentMode.CASH,
                null);
        assertEquals(new BigDecimal("751.00"), subtotal);
        assertEquals(new BigDecimal("251.00"), item2.getLineTotal());

        // Overpayment rejected
        assertThrows(ValidationException.class, () -> BillingRules.validate(
                List.of(item1), BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO,
                new BigDecimal("500.01"), PaymentMode.CASH, null));

        // Unverified UPI reference rejected
        assertThrows(ValidationException.class, () -> BillingRules.payment(
                new BigDecimal("100.00"), PaymentMode.UPI, "PENDING"));
    }

    @Test
    void cashierShiftReconciliationDetectsDiscrepancyAndPreventsDuplicateOpenShift() {
        MemoryAuditRepo audit = new MemoryAuditRepo();
        AuthService billing = loggedInAs(Role.BILLING, 5, audit);
        InMemoryShiftRepo repo = new InMemoryShiftRepo();
        CashierShiftService service = new CashierShiftService(repo, billing, audit);

        CashierShift opened = service.openShift(new BigDecimal("1000.00"));
        assertEquals("OPEN", opened.getStatus());

        assertThrows(ValidationException.class, () -> service.openShift(new BigDecimal("500.00")));

        // Suppose 500.00 physical cash was collected; actual counted is 1450.00 (-50 discrepancy)
        repo.cashCollected = new BigDecimal("500.00");
        CashierShift closed = service.closeMyShift(new BigDecimal("1450.00"), "Short by 50");
        assertEquals(new BigDecimal("1500.00"), closed.getExpectedCash());
        assertEquals(new BigDecimal("-50.00"), closed.getCashDifference());
        assertTrue(audit.logs.stream().anyMatch(l ->
                AuditAction.CASH_DISCREPANCY_RECORDED.name().equals(l.action())));
    }

    @Test
    void generatesValidPdfInvoiceAndPaymentReceiptWithSyntheticData() throws Exception {
        Patient p = new Patient();
        p.setUhid("HMS-2026-9001");
        p.setFullName("Synthetic Patient");
        p.setPhone("9876543210");
        p.setAge(34);
        p.setGender(Gender.MALE);

        InvoiceItem item = new InvoiceItem();
        item.setItemType("CONSULTATION");
        item.setDescription("OPD Consultation");
        item.setQuantity(1);
        item.setUnitPrice(new BigDecimal("500.00"));
        item.setLineTotal(new BigDecimal("500.00"));

        Invoice inv = new Invoice();
        inv.setInvoiceNo("INV-TEST-PHASE15-001");
        inv.setSubtotal(new BigDecimal("500.00"));
        inv.setTotalAmount(new BigDecimal("500.00"));
        inv.setPaidAmount(new BigDecimal("300.00"));
        inv.setStatus(InvoiceStatus.PARTIAL);
        inv.setCreatedAt(LocalDateTime.now());
        inv.setItems(List.of(item));

        PaymentRecord pr = new PaymentRecord();
        pr.setReceiptNo("RCPT-TEST-PHASE15-001");
        pr.setInvoiceNo(inv.getInvoiceNo());
        pr.setAmount(new BigDecimal("300.00"));
        pr.setPaymentMode(PaymentMode.CASH);
        pr.setCreatedAt(LocalDateTime.now());

        Path invPdf = PdfReceiptGenerator.generateInvoicePdf(inv, p, "Test Billing Clerk");
        Path rcptPdf = PdfReceiptGenerator.generatePaymentReceiptPdf(pr, inv, p);

        assertTrue(Files.exists(invPdf) && Files.size(invPdf) > 100);
        assertTrue(Files.exists(rcptPdf) && Files.size(rcptPdf) > 100);
        String invMagic = new String(Files.readAllBytes(invPdf), 0, 5);
        assertEquals("%PDF-", invMagic);

        Files.deleteIfExists(invPdf);
        Files.deleteIfExists(rcptPdf);
    }

    @Test
    void enforcesFinancialRolePermissions() {
        assertFalse(RolePermissionPolicy.hasPermission(Role.PHARMACIST, Permission.NON_PHARMACY_BILLING));
        assertFalse(RolePermissionPolicy.hasPermission(Role.PHARMACIST, Permission.MANAGE_CASHIER_SHIFTS));
        assertFalse(RolePermissionPolicy.hasPermission(Role.PHARMACIST, Permission.VIEW_FINANCIAL_REPORTS));
        assertFalse(RolePermissionPolicy.hasPermission(Role.DOCTOR, Permission.CREATE_INVOICE));
        assertTrue(RolePermissionPolicy.hasPermission(Role.BILLING, Permission.VIEW_FINANCIAL_REPORTS));
        assertTrue(RolePermissionPolicy.hasPermission(Role.ADMIN, Permission.MANAGE_SERVICES));
    }
}
