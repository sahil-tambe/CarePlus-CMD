package com.hms.service;

import com.hms.exception.ValidationException;
import com.hms.model.*;
import com.hms.repository.*;
import com.hms.security.LoginAttemptService;
import com.hms.security.Permission;
import com.hms.security.RolePermissionPolicy;
import org.junit.jupiter.api.Test;
import org.mindrot.jbcrypt.BCrypt;

import java.math.BigDecimal;
import java.sql.Connection;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

class Phase17PharmacyTest {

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

    @Test
    void rbacEnforcesPhase17PermissionsAcrossRoles() {
        assertTrue(RolePermissionPolicy.hasPermission(Role.ADMIN, Permission.APPROVE_PURCHASE_ORDER));
        assertTrue(RolePermissionPolicy.hasPermission(Role.ADMIN, Permission.APPROVE_STOCK_ADJUSTMENT));

        assertTrue(RolePermissionPolicy.hasPermission(Role.PHARMACIST, Permission.MANAGE_MEDICINE_CATALOG));
        assertTrue(RolePermissionPolicy.hasPermission(Role.PHARMACIST, Permission.CREATE_PURCHASE_ORDER));
        assertTrue(RolePermissionPolicy.hasPermission(Role.PHARMACIST, Permission.RECEIVE_GOODS));
        assertTrue(RolePermissionPolicy.hasPermission(Role.PHARMACIST, Permission.DISPENSE_MEDICINE));
        assertTrue(RolePermissionPolicy.hasPermission(Role.PHARMACIST, Permission.REQUEST_STOCK_ADJUSTMENT));
        assertFalse(RolePermissionPolicy.hasPermission(Role.PHARMACIST, Permission.APPROVE_PURCHASE_ORDER));
        assertFalse(RolePermissionPolicy.hasPermission(Role.PHARMACIST, Permission.APPROVE_STOCK_ADJUSTMENT));

        assertTrue(RolePermissionPolicy.hasPermission(Role.BILLING, Permission.VIEW_PHARMACY_CATALOG));
        assertTrue(RolePermissionPolicy.hasPermission(Role.BILLING, Permission.VIEW_PHARMACY_REPORTS));
        assertFalse(RolePermissionPolicy.hasPermission(Role.BILLING, Permission.MANAGE_MEDICINE_CATALOG));
        assertFalse(RolePermissionPolicy.hasPermission(Role.BILLING, Permission.REQUEST_STOCK_ADJUSTMENT));

        assertTrue(RolePermissionPolicy.hasPermission(Role.RECEPTION, Permission.VIEW_PHARMACY_CATALOG));
        assertFalse(RolePermissionPolicy.hasPermission(Role.RECEPTION, Permission.DISPENSE_MEDICINE));

        assertTrue(RolePermissionPolicy.hasPermission(Role.DOCTOR, Permission.VIEW_PHARMACY_CATALOG));
        assertFalse(RolePermissionPolicy.hasPermission(Role.DOCTOR, Permission.MANAGE_SUPPLIERS));
    }

    @Test
    void medicineBatchSellabilityRejectsExpiredQuarantinedRecalledAndLegacyIncomplete() {
        LocalDate today = LocalDate.now();
        MedicineBatch valid = new MedicineBatch();
        valid.setStatus(BatchStatus.AVAILABLE);
        valid.setAvailableQty(10);
        valid.setExpiryDate(today.plusDays(30));
        valid.setLegacyIncomplete(false);
        assertTrue(valid.isSellable(today));

        MedicineBatch expired = new MedicineBatch();
        expired.setStatus(BatchStatus.AVAILABLE);
        expired.setAvailableQty(10);
        expired.setExpiryDate(today);
        assertFalse(expired.isSellable(today));

        MedicineBatch quarantined = new MedicineBatch();
        quarantined.setStatus(BatchStatus.QUARANTINED);
        quarantined.setAvailableQty(10);
        quarantined.setExpiryDate(today.plusDays(30));
        assertFalse(quarantined.isSellable(today));

        MedicineBatch recalled = new MedicineBatch();
        recalled.setStatus(BatchStatus.RECALLED);
        recalled.setAvailableQty(10);
        recalled.setExpiryDate(today.plusDays(30));
        assertFalse(recalled.isSellable(today));

        MedicineBatch legacyIncomplete = new MedicineBatch();
        legacyIncomplete.setStatus(BatchStatus.AVAILABLE);
        legacyIncomplete.setAvailableQty(10);
        legacyIncomplete.setExpiryDate(today.plusDays(30));
        legacyIncomplete.setLegacyIncomplete(true);
        assertFalse(legacyIncomplete.isSellable(today));
    }

    @Test
    void catalogAndSupplierValidationRejectsInvalidInputs() {
        PharmacyCatalogRepository stubRepo = new PharmacyCatalogRepository() {
            @Override
            public Medicine createMedicine(Medicine m, User actor, AuditRepository auditRepo) {
                m.setMedicineId(100);
                return m;
            }

            @Override
            public Supplier createSupplier(Supplier s, User actor, AuditRepository auditRepo) {
                s.setSupplierId(200);
                return s;
            }
        };
        PharmacyCatalogService svc = new PharmacyCatalogService(
                stubRepo, loggedInAs(Role.PHARMACIST, 5, "pharm1"), new MemoryAuditRepo());

        Medicine badSku = new Medicine();
        badSku.setName("Test Med");
        badSku.setUnitPrice(new BigDecimal("10.00"));
        assertThrows(ValidationException.class, () -> svc.registerMedicine(badSku));

        Medicine negPrice = new Medicine();
        negPrice.setSkuCode("SKU-1");
        negPrice.setName("Test Med");
        negPrice.setUnitPrice(new BigDecimal("-1.00"));
        assertThrows(ValidationException.class, () -> svc.registerMedicine(negPrice));

        Supplier badSup = new Supplier();
        badSup.setSupplierCode("SUP-1");
        badSup.setBusinessName("MedSupply");
        assertThrows(ValidationException.class, () -> svc.registerSupplier(badSup));
    }

    @Test
    void procurementValidationRejectsExpiredGrnAndMismatchedQuantities() {
        ProcurementService svc = new ProcurementService(
                new ProcurementRepository(), loggedInAs(Role.PHARMACIST, 5, "pharm1"), new MemoryAuditRepo());

        PurchaseOrder emptyPo = new PurchaseOrder();
        emptyPo.setSupplierId(1);
        assertThrows(ValidationException.class, () -> svc.createPurchaseOrder(emptyPo));

        GoodsReceipt expiredGrn = new GoodsReceipt();
        expiredGrn.setSupplierId(1);
        expiredGrn.setSupplierInvoiceNo("SINV-1");
        GoodsReceiptItem item = new GoodsReceiptItem();
        item.setMedicineId(1);
        item.setManufacturerBatchNo("B1");
        item.setExpiryDate(LocalDate.now().minusDays(1));
        item.setReceivedQty(10);
        item.setAcceptedQty(10);
        item.setRejectedQty(0);
        item.setUnitCost(new BigDecimal("20.00"));
        expiredGrn.getItems().add(item);
        assertThrows(ValidationException.class, () -> svc.receiveGoods(expiredGrn));

        item.setExpiryDate(LocalDate.now().plusDays(180));
        item.setAcceptedQty(8);
        item.setRejectedQty(1); // 8 + 1 != 10
        assertThrows(ValidationException.class, () -> svc.receiveGoods(expiredGrn));
    }

    @Test
    void stockAdjustmentAndReturnValidationEnforcePermissionsAndBounds() {
        PharmacyInventoryService pharmSvc = new PharmacyInventoryService(
                new PharmacyInventoryRepository(), loggedInAs(Role.PHARMACIST, 5, "pharm1"), new MemoryAuditRepo());

        assertThrows(ValidationException.class,
                () -> pharmSvc.requestStockAdjustment(1, -2, "DAMAGED", "Broken vials"));
        assertThrows(ValidationException.class,
                () -> pharmSvc.requestStockAdjustment(1, 5, "DAMAGED", "no"));
        assertThrows(ValidationException.class,
                () -> pharmSvc.processPatientReturn(1, 1, 0, "Returned", "INTACT_SEALED", false, null));

        // Pharmacist cannot approve stock adjustments
        assertThrows(com.hms.exception.HmsException.class, () -> pharmSvc.approveStockAdjustment(1));
    }

    @Test
    void pharmacyFinancialReportFlagsIncompleteCostAndMarginExplicitly() {
        PharmacyFinancialReport rep = new PharmacyFinancialReport(
                new BigDecimal("1000.00"), true,
                new BigDecimal("1500.00"),
                new BigDecimal("1000.00"),
                new BigDecimal("400.00"),
                new BigDecimal("500.00"),
                new BigDecimal("500.00"),
                BigDecimal.ZERO,
                new BigDecimal("300.00"),
                new BigDecimal("200.00"),
                true);
        assertTrue(rep.costValuationIncomplete());
        assertTrue(rep.marginIncomplete());
        assertEquals(new BigDecimal("200.00"), rep.estimatedGrossMargin());
    }
}
