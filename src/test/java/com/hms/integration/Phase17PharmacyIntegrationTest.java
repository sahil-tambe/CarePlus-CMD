package com.hms.integration;

import com.hms.config.DatabaseConfig;
import com.hms.exception.ValidationException;
import com.hms.model.*;
import com.hms.repository.*;
import com.hms.security.LoginAttemptService;
import com.hms.service.*;
import org.junit.jupiter.api.*;
import org.mindrot.jbcrypt.BCrypt;

import java.math.BigDecimal;
import java.sql.*;
import java.time.LocalDate;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

@org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable(named = "HMS_RUN_DB_TESTS", matches = "true")
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class Phase17PharmacyIntegrationTest {

    private static int admin1Id;
    private static int admin2Id;
    private static int pharmId;
    private static int patientId;
    private static int supplierId;
    private static int fefoMedId;
    private static int rxMedId;
    private static int poId;
    private static int poItemId;
    private static int batchAId;
    private static int batchBId;
    private static int quarantinedBatchId;
    private static int dispensedInvoiceId;

    private static AuthService admin1Auth;
    private static AuthService admin2Auth;
    private static AuthService pharmAuth;
    private static AuthService billingAuth;

    @BeforeAll
    static void setupIsolatedDb() throws Exception {
        String testDbUrl = System.getenv("HMS_TEST_DB_URL");
        if (testDbUrl == null || testDbUrl.isBlank()) {
            throw new IllegalStateException("HMS_TEST_DB_URL must be set for DB integration tests.");
        }
        String lower = testDbUrl.toLowerCase(Locale.ROOT);
        if (!lower.contains("hms_cmd_test")) {
            throw new IllegalStateException("Refusing to run against non-test DB: " + testDbUrl);
        }

        String adminUser = envOrDefault("HMS_TEST_ADMIN_USER", "postgres");
        String adminPass = envOrDefault("HMS_TEST_ADMIN_PASSWORD", "");
        try (Connection conn = DriverManager.getConnection(testDbUrl, adminUser, adminPass)) {
            admin1Id = ensureUser(conn, "p17_admin1", Role.ADMIN);
            admin2Id = ensureUser(conn, "p17_admin2", Role.ADMIN);
            pharmId = ensureUser(conn, "p17_pharm1", Role.PHARMACIST);
            ensureUser(conn, "p17_billing1", Role.BILLING);
            patientId = ensurePatient(conn);
        }

        String appUser = envOrDefault("HMS_DB_USERNAME", "careplus_app");
        String appPass = System.getenv("HMS_DB_PASSWORD");
        if (appPass == null) appPass = DatabaseConfig.getProperty("db.password");
        DatabaseConfig.switchDatabase(testDbUrl, appUser, appPass);

        admin1Auth = login("p17_admin1");
        admin2Auth = login("p17_admin2");
        pharmAuth = login("p17_pharm1");
        billingAuth = login("p17_billing1");
    }

    @Test
    @Order(1)
    void legacyInventoryReconcilesWithBatchesAndOpeningMovements() throws Exception {
        try (Connection conn = DatabaseConfig.getConnection();
                Statement st = conn.createStatement();
                ResultSet rs = st.executeQuery("""
                        SELECT m.medicine_id, m.stock_qty,
                               COALESCE(SUM(mb.available_qty) FILTER (WHERE mb.status = 'AVAILABLE'), 0) AS batch_sum
                        FROM medicines m
                        LEFT JOIN medicine_batches mb ON m.medicine_id = mb.medicine_id
                        GROUP BY m.medicine_id, m.stock_qty
                        """)) {
            int count = 0;
            while (rs.next()) {
                assertEquals(rs.getInt("stock_qty"), rs.getInt("batch_sum"));
                count++;
            }
            assertTrue(count >= 3);
        }
    }

    @Test
    @Order(2)
    void supplierCatalogPurchaseOrderAndGrnWorkflow() {
        PharmacyCatalogService pharmCat = new PharmacyCatalogService(
                new PharmacyCatalogRepository(), pharmAuth, new AuditRepository());
        ProcurementService procPharm = new ProcurementService(
                new ProcurementRepository(), pharmAuth, new AuditRepository());
        ProcurementService procAdmin = new ProcurementService(
                new ProcurementRepository(), admin1Auth, new AuditRepository());

        Supplier sup = new Supplier();
        sup.setSupplierCode("SUP-P17-" + System.currentTimeMillis());
        sup.setBusinessName("Apex Pharma Distributors");
        sup.setContactNumber("9876500001");
        sup = pharmCat.registerSupplier(sup);
        supplierId = sup.getSupplierId();

        Medicine m1 = new Medicine();
        m1.setSkuCode("P17-FEFO-" + System.currentTimeMillis());
        m1.setName("Azithromycin 500mg");
        m1.setGenericName("Azithromycin");
        m1.setCategory("TABLET");
        m1.setUnitPrice(new BigDecimal("100.00"));
        m1.setReorderLevel(5);
        m1 = pharmCat.registerMedicine(m1);
        fefoMedId = m1.getMedicineId();

        Medicine m2 = new Medicine();
        m2.setSkuCode("P17-RX-" + System.currentTimeMillis());
        m2.setName("Morphine Sulfate 10mg");
        m2.setCategory("INJECTION");
        m2.setUnitPrice(new BigDecimal("250.00"));
        m2.setPrescriptionRequired(true);
        m2 = pharmCat.registerMedicine(m2);
        rxMedId = m2.getMedicineId();

        PurchaseOrder po = new PurchaseOrder();
        po.setSupplierId(supplierId);
        PurchaseOrderItem poi = new PurchaseOrderItem();
        poi.setMedicineId(fefoMedId);
        poi.setOrderedQty(20);
        poi.setAgreedUnitCost(new BigDecimal("60.00"));
        po.getItems().add(poi);
        po = procPharm.createPurchaseOrder(po);
        poId = po.getPoId();
        poItemId = po.getItems().get(0).getPoItemId();
        assertEquals(0, pharmCat.getMedicine(fefoMedId).getStockQty());

        // Pharmacist cannot approve PO
        assertThrows(com.hms.exception.HmsException.class, () -> procPharm.approvePurchaseOrder(poId));
        PurchaseOrder approved = procAdmin.approvePurchaseOrder(poId);
        assertEquals(PurchaseOrderStatus.APPROVED, approved.getStatus());

        // Receive Batch A (expiring in 30 days, qty 5 accepted + 2 rejected)
        GoodsReceipt grn1 = new GoodsReceipt();
        grn1.setPoId(poId);
        grn1.setSupplierId(supplierId);
        grn1.setSupplierInvoiceNo("SINV-A-" + System.currentTimeMillis());
        GoodsReceiptItem gi1 = new GoodsReceiptItem();
        gi1.setPoItemId(poItemId);
        gi1.setMedicineId(fefoMedId);
        gi1.setManufacturerBatchNo("BATCH-A");
        gi1.setExpiryDate(LocalDate.now().plusDays(30));
        gi1.setReceivedQty(7);
        gi1.setAcceptedQty(5);
        gi1.setRejectedQty(2);
        gi1.setUnitCost(new BigDecimal("60.00"));
        grn1.getItems().add(gi1);
        grn1 = procPharm.receiveGoods(grn1);
        batchAId = grn1.getItems().get(0).getBatchId();
        assertEquals(5, pharmCat.getMedicine(fefoMedId).getStockQty());

        // Duplicate supplier invoice blocked
        GoodsReceipt dupGrn = new GoodsReceipt();
        dupGrn.setPoId(poId);
        dupGrn.setSupplierId(supplierId);
        dupGrn.setSupplierInvoiceNo(grn1.getSupplierInvoiceNo());
        dupGrn.getItems().add(gi1);
        assertThrows(ValidationException.class, () -> procPharm.receiveGoods(dupGrn));

        // Receive Batch B (expiring in 180 days, qty 10 accepted)
        GoodsReceipt grn2 = new GoodsReceipt();
        grn2.setPoId(poId);
        grn2.setSupplierId(supplierId);
        grn2.setSupplierInvoiceNo("SINV-B-" + System.currentTimeMillis());
        GoodsReceiptItem gi2 = new GoodsReceiptItem();
        gi2.setPoItemId(poItemId);
        gi2.setMedicineId(fefoMedId);
        gi2.setManufacturerBatchNo("BATCH-B");
        gi2.setExpiryDate(LocalDate.now().plusDays(180));
        gi2.setReceivedQty(10);
        gi2.setAcceptedQty(10);
        gi2.setRejectedQty(0);
        gi2.setUnitCost(new BigDecimal("60.00"));
        grn2.getItems().add(gi2);
        grn2 = procPharm.receiveGoods(grn2);
        batchBId = grn2.getItems().get(0).getBatchId();
        assertEquals(15, pharmCat.getMedicine(fefoMedId).getStockQty());

        // Receive Batch for Rx medicine (qty 5)
        GoodsReceipt grnRx = new GoodsReceipt();
        grnRx.setSupplierId(supplierId);
        grnRx.setSupplierInvoiceNo("SINV-RX-" + System.currentTimeMillis());
        GoodsReceiptItem giRx = new GoodsReceiptItem();
        giRx.setMedicineId(rxMedId);
        giRx.setManufacturerBatchNo("BATCH-RX");
        giRx.setExpiryDate(LocalDate.now().plusDays(120));
        giRx.setReceivedQty(5);
        giRx.setAcceptedQty(5);
        giRx.setRejectedQty(0);
        giRx.setUnitCost(new BigDecimal("150.00"));
        grnRx.getItems().add(giRx);
        procPharm.receiveGoods(grnRx);

        // Also record a quarantined batch expiring in 10 days (must never be dispensed)
        GoodsReceipt grnQuar = new GoodsReceipt();
        grnQuar.setSupplierId(supplierId);
        grnQuar.setSupplierInvoiceNo("SINV-Q-" + System.currentTimeMillis());
        GoodsReceiptItem giQ = new GoodsReceiptItem();
        giQ.setMedicineId(fefoMedId);
        giQ.setManufacturerBatchNo("BATCH-Q");
        giQ.setExpiryDate(LocalDate.now().plusDays(10));
        giQ.setReceivedQty(5);
        giQ.setAcceptedQty(5);
        giQ.setRejectedQty(0);
        giQ.setUnitCost(new BigDecimal("60.00"));
        grnQuar.getItems().add(giQ);
        grnQuar = procPharm.receiveGoods(grnQuar);
        quarantinedBatchId = grnQuar.getItems().get(0).getBatchId();
        new PharmacyInventoryService(new PharmacyInventoryRepository(), pharmAuth, new AuditRepository())
                .quarantineBatch(quarantinedBatchId, "Packaging check");
        assertEquals(15, pharmCat.getMedicine(fefoMedId).getStockQty());
    }

    @Test
    @Order(3)
    void fefoDispensingAllocatesEarliestBatchAndEnforcesPrescriptionGuard() throws Exception {
        BillingService billing = new BillingService();
        PharmacyCatalogService pharmCat = new PharmacyCatalogService(
                new PharmacyCatalogRepository(), pharmAuth, new AuditRepository());

        // Rx-required medicine blocked without clinical confirmation
        InvoiceItem rxItem = new InvoiceItem();
        rxItem.setItemType("PHARMACY");
        rxItem.setMedicineId(rxMedId);
        rxItem.setDescription("Morphine Sulfate 10mg");
        rxItem.setQuantity(1);
        rxItem.setUnitPrice(new BigDecimal("250.00"));
        assertThrows(ValidationException.class, () -> billing.createPharmacyInvoiceWithPrescriptionCheck(
                1, patientId, List.of(rxItem), new BigDecimal("250.00"), PaymentMode.CASH, null, pharmId, false));

        // Dispense 7 units of fefoMedId -> should take 5 from Batch A (depleted) + 2 from Batch B (8 left)
        InvoiceItem item = new InvoiceItem();
        item.setItemType("PHARMACY");
        item.setMedicineId(fefoMedId);
        item.setDescription("Azithromycin 500mg");
        item.setQuantity(7);
        item.setUnitPrice(new BigDecimal("100.00"));
        Invoice inv = billing.createPharmacyInvoiceWithPrescriptionCheck(
                1, patientId, List.of(item), new BigDecimal("700.00"), PaymentMode.CASH, null, pharmId, false);
        dispensedInvoiceId = inv.getInvoiceId();

        assertEquals(8, pharmCat.getMedicine(fefoMedId).getStockQty());
        List<MedicineBatch> batches = pharmCat.getBatchesForMedicine(fefoMedId, false);
        MedicineBatch bA = batches.stream().filter(b -> b.getBatchId() == batchAId).findFirst().orElseThrow();
        MedicineBatch bB = batches.stream().filter(b -> b.getBatchId() == batchBId).findFirst().orElseThrow();
        assertEquals(0, bA.getAvailableQty());
        assertEquals(BatchStatus.DEPLETED, bA.getStatus());
        assertEquals(8, bB.getAvailableQty());
    }

    @Test
    @Order(4)
    void patientReturnDefaultsToQuarantineAndSupplierReturnCreditsInvoice() {
        PharmacyInventoryService invSvc = new PharmacyInventoryService(
                new PharmacyInventoryRepository(), pharmAuth, new AuditRepository());
        PharmacyCatalogService pharmCat = new PharmacyCatalogService(
                new PharmacyCatalogRepository(), pharmAuth, new AuditRepository());

        // Return 2 units from Batch A -> quarantined, stock_qty stays 8
        MedicineReturn ptRet = invSvc.processPatientReturn(
                dispensedInvoiceId, batchAId, 2, "Patient adverse reaction", "OPENED", false, null);
        assertFalse(ptRet.isRestocked());
        assertEquals(8, pharmCat.getMedicine(fefoMedId).getStockQty());

        // Exceeding sold qty (5 on Batch A, 2 already returned, try 4) -> blocked
        assertThrows(ValidationException.class, () -> invSvc.processPatientReturn(
                dispensedInvoiceId, batchAId, 4, "Too many", "OPENED", false, null));

        // Supplier return of 3 units from Batch B -> stock_qty becomes 5
        invSvc.processSupplierReturn(supplierId, batchBId, 3, "Short expiry agreement");
        assertEquals(5, pharmCat.getMedicine(fefoMedId).getStockQty());
    }

    @Test
    @Order(5)
    void concurrentDispensingPreventsOversellingAndNegativeStock() throws Exception {
        BillingService billing = new BillingService();
        int threads = 6;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);
        AtomicInteger success = new AtomicInteger(0);
        AtomicInteger rejected = new AtomicInteger(0);

        List<Future<?>> futures = new ArrayList<>();
        for (int i = 0; i < threads; i++) {
            futures.add(pool.submit(() -> {
                start.await();
                InvoiceItem it = new InvoiceItem();
                it.setItemType("PHARMACY");
                it.setMedicineId(fefoMedId);
                it.setDescription("Azithromycin 500mg");
                it.setQuantity(2);
                it.setUnitPrice(new BigDecimal("100.00"));
                try {
                    billing.createPharmacyInvoiceWithPrescriptionCheck(
                            1, patientId, List.of(it), new BigDecimal("200.00"), PaymentMode.CASH, null, pharmId, false);
                    success.incrementAndGet();
                } catch (ValidationException ve) {
                    rejected.incrementAndGet();
                }
                return null;
            }));
        }
        start.countDown();
        for (Future<?> f : futures) f.get(15, TimeUnit.SECONDS);
        pool.shutdown();

        // 5 units available, each thread asks for 2 -> max 2 can succeed (4 deducted, 1 remaining)
        assertEquals(2, success.get());
        assertEquals(4, rejected.get());
        PharmacyCatalogService pharmCat = new PharmacyCatalogService(
                new PharmacyCatalogRepository(), pharmAuth, new AuditRepository());
        assertEquals(1, pharmCat.getMedicine(fefoMedId).getStockQty());
    }

    @Test
    @Order(6)
    void stockAdjustmentMakerCheckerAndConcurrentPhase16RefundWork() throws Exception {
        PharmacyInventoryService pharmInv = new PharmacyInventoryService(
                new PharmacyInventoryRepository(), pharmAuth, new AuditRepository());
        PharmacyInventoryService adminInv = new PharmacyInventoryService(
                new PharmacyInventoryRepository(), admin1Auth, new AuditRepository());

        // Pharmacist requests adjustment on Batch B (currently 1 left -> counted 4)
        StockAdjustment adj = pharmInv.requestStockAdjustment(batchBId, 4, "AUTHORIZED_CORRECTION", "Recounted sealed strip");
        assertThrows(com.hms.exception.HmsException.class, () -> pharmInv.approveStockAdjustment(adj.getAdjustmentId()));
        adminInv.approveStockAdjustment(adj.getAdjustmentId());
        adminInv.executeStockAdjustment(adj.getAdjustmentId());
        assertThrows(ValidationException.class, () -> adminInv.executeStockAdjustment(adj.getAdjustmentId()));

        // Verify reports run cleanly on DB
        assertNotNull(adminInv.getAlerts());
        assertNotNull(adminInv.getFinancialReport());

        // Phase 16 concurrent refund execution test on dispensedInvoiceId (700.00 payment)
        FinancialApprovalRepository finRepo = new FinancialApprovalRepository();
        InvoiceRepository invRepo = new InvoiceRepository();
        String invNo = finRepo.findInvoiceNoById(dispensedInvoiceId);
        int payId = invRepo.findPaymentsByInvoice(dispensedInvoiceId).get(0).getPaymentId();

        FinancialApprovalService reqSvc = new FinancialApprovalService(finRepo, invRepo, billingAuth, new AuditRepository());
        FinancialApprovalService appSvc = new FinancialApprovalService(finRepo, invRepo, admin1Auth, new AuditRepository());
        FinancialApprovalService execSvc = new FinancialApprovalService(finRepo, invRepo, admin2Auth, new AuditRepository());

        FinancialApprovalRequest r1 = reqSvc.requestRefund(invNo, payId, new BigDecimal("500.00"), "Return 1");
        FinancialApprovalRequest r2 = reqSvc.requestRefund(invNo, payId, new BigDecimal("500.00"), "Return 2");
        appSvc.approveRequest(r1.getRequestId(), "OK");
        appSvc.approveRequest(r2.getRequestId(), "OK");

        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch latch = new CountDownLatch(1);
        AtomicInteger ok = new AtomicInteger(0);
        AtomicInteger fail = new AtomicInteger(0);
        for (int reqId : List.of(r1.getRequestId(), r2.getRequestId())) {
            pool.submit(() -> {
                latch.await();
                try {
                    execSvc.executeRequest(reqId, "REF-CONC");
                    ok.incrementAndGet();
                } catch (ValidationException ve) {
                    fail.incrementAndGet();
                }
                return null;
            });
        }
        latch.countDown();
        pool.shutdown();
        assertTrue(pool.awaitTermination(15, TimeUnit.SECONDS));
        assertEquals(1, ok.get());
        assertEquals(1, fail.get());
    }

    private static int ensureUser(Connection conn, String username, Role role) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement("SELECT user_id FROM users WHERE username = ?")) {
            ps.setString(1, username);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) return rs.getInt(1);
            }
        }
        String hash = BCrypt.hashpw("TestPass123!", BCrypt.gensalt(4));
        try (PreparedStatement ps = conn.prepareStatement("""
                INSERT INTO users (branch_id, username, password_hash, full_name, role, is_active, must_change_password)
                VALUES (1, ?, ?, ?, ?, TRUE, FALSE)
                RETURNING user_id
                """)) {
            ps.setString(1, username);
            ps.setString(2, hash);
            ps.setString(3, username);
            ps.setString(4, role.name());
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return rs.getInt(1);
            }
        }
    }

    private static int ensurePatient(Connection conn) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement("SELECT patient_id FROM patients WHERE branch_id = 1 LIMIT 1")) {
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) return rs.getInt(1);
            }
        }
        throw new IllegalStateException("Expected at least one patient in hms_cmd_test.");
    }

    private static AuthService login(String username) {
        AuthService auth = new AuthService(new UserRepository(), new LoginAttemptService(), new AuditService(new AuditRepository()));
        auth.login(username, "TestPass123!");
        return auth;
    }

    private static String envOrDefault(String key, String def) {
        String v = System.getenv(key);
        return v == null ? def : v;
    }
}
