# CarePlus HMS (`CarePlus-CMD-v1.1`) — Phase 17 Completion Report: Advanced Pharmacy, Procurement & Batch-Based Inventory Management

**Status:** Completed & Verified  
**Date:** 2026-12-04  
**Project Root:** `/Users/sahil/Desktop/CarePlus-CMD-v1.1`  
**Active Development Database:** `hms_cmd_manual` (PostgreSQL 16, restricted account `careplus_app`)

---

## 1. Existing Pharmacy Architecture Inspection
- Prior to Phase 17, `medicines` stored flat single-row stock (`sku_code`, `name`, `category`, `batch_no`, `expiry_date`, `unit_price`, `stock_qty`, `reorder_level`).
- Only `BillingService.java` deducted `medicines.stock_qty` (on `"PHARMACY"` invoice items) and `AutomationScheduler.java` logged basic `stock_qty <= reorder_level` or `expiry_date <= +30d` warnings.
- `ConsoleMenu.handleMedicineCatalog()` queried `medicines` directly via inline SQL.

## 2. Initial Inventory Reconciliation
- Verified `hms_cmd_manual` prior to migration:
  - `1 | MED-001 | Paracetamol 650mg (Strip of 15) | B2601 | 2027-12-31 | INR 32.00 | stock_qty = 120`
  - `2 | MED-002 | Amoxicillin 500mg (Strip of 10) | B2602 | 2027-08-30 | INR 95.00 | stock_qty = 58` (2 units sold on `invoice_id = 2`)
  - `3 | MED-003 | Pantoprazole 40mg (Strip of 15) | B2603 | 2028-03-15 | INR 110.00 | stock_qty = 8` (below `reorder_level = 15`)
- Financial baseline preserved: `3` invoices, `INR 691.00` billed, `INR 691.00` collected.

## 3. Identified Weaknesses
- Single-batch-per-medicine column design prevented tracking multiple supplier deliveries, distinct expiry dates, purchase costs, or quarantined/recalled stock.
- No supplier master, purchase order workflow, goods receipt validation, or append-only stock movement ledger.
- No prescription-required dispensing guard, no patient/supplier return workflow, and no maker-checker physical stock adjustment controls.

## 4. Features Implemented
- Configurable `medicine_categories` and enriched `medicines` catalog (generic/brand/manufacturer, dosage strength/form, package size, UOM, storage requirements, barcode, `prescription_required`, `is_active`).
- Full supplier registration, activation/deactivation, search, and payable tracking (`suppliers`, `supplier_invoices`, `supplier_payments`).
- Batch-based inventory (`medicine_batches`) with FEFO dispensing (`BillingService`), purchase orders (`purchase_orders`), goods receipts (`goods_receipts`), append-only `stock_movements`, patient/supplier returns (`medicine_returns`), maker-checker `stock_adjustments`, configurable 7/30/60/90-day alerts (`pharmacy_alert_config`), expiry disposal, and valuation/margin reporting.

## 5. Files Created and Modified
- **Migration:** `src/main/resources/db/migrations/V17_1__pharmacy_batch_procurement_inventory.sql`
- **Models:** `Medicine.java` (enhanced), `BatchStatus.java`, `PurchaseOrderStatus.java`, `StockMovementType.java`, `Supplier.java`, `MedicineBatch.java`, `PurchaseOrder.java`, `PurchaseOrderItem.java`, `GoodsReceipt.java`, `GoodsReceiptItem.java`, `SupplierInvoice.java`, `SupplierPayment.java`, `StockMovement.java`, `MedicineReturn.java`, `StockAdjustment.java`, `PharmacyAlertReport.java`, `PharmacyFinancialReport.java`, `AuditAction.java`
- **Security:** `Permission.java`, `RolePermissionPolicy.java`, `MenuAction.java`
- **Repositories & Services:** `PharmacyCatalogRepository.java`, `PharmacyCatalogService.java`, `ProcurementRepository.java`, `ProcurementService.java`, `PharmacyInventoryRepository.java`, `PharmacyInventoryService.java`, `BillingService.java`, `AutomationScheduler.java`
- **UI & Tests:** `ConsoleMenu.java`, `RolePermissionPolicyTest.java`, `Phase17PharmacyTest.java`, `Phase17PharmacyIntegrationTest.java`

## 6. Database Migrations
- Verified pre-migration backup saved at `backups/pre_phase17_hms_cmd_manual.sql` (`0600`, 88 KB).
- `V17_1__pharmacy_batch_procurement_inventory.sql` applied cleanly to `hms_cmd_manual` and granted `SELECT, INSERT, UPDATE` (no `DELETE` or `TRUNCATE`) plus sequence `USAGE, SELECT` to `careplus_app`.

## 7. Legacy Inventory Migration
- All 3 existing `medicines` rows were migrated into `medicine_batches` (`is_legacy_incomplete = FALSE` since batch_no and expiry_date were present; `purchase_unit_cost = NULL` without fabricating historical costs) and logged in `stock_movements` as `OPENING_BALANCE`.
- Any future legacy stock lacking an expiry date is automatically marked `QUARANTINED` + `is_legacy_incomplete = TRUE` so it cannot be dispensed unsafely.

## 8. Medicine Management Workflow
- `PharmacyCatalogService` enforces `MANAGE_MEDICINE_CATALOG`, validates SKU/name/non-negative price/reorder level, prevents duplicate SKU/barcode (`23505`), and records `MEDICINE_REGISTERED` / `MEDICINE_UPDATED` / `MEDICINE_PRICE_UPDATED` audits atomically.

## 9. Supplier Management Workflow
- `PharmacyCatalogService` & `ProcurementService` manage supplier registration, updates, activation/deactivation, search, purchase orders, supplier invoices, and payments without permitting destructive supplier deletion.

## 10. Purchase Order Workflow
- Lifecycle: `DRAFT` -> `SUBMITTED` -> `APPROVED` -> `PARTIALLY_RECEIVED` -> `RECEIVED` (or `CANCELLED`).
- Creating a PO never alters stock; `approvePurchaseOrder` enforces `APPROVE_PURCHASE_ORDER`.

## 11. Goods Receipt Workflow
- `ProcurementRepository.receiveGoods` validates future expiry dates (rejects expired stock), enforces `accepted + rejected = received`, prevents over-receipt unless authorized, prevents duplicate `(branch_id, supplier_id, supplier_invoice_no)` processing, flags near-expiry items, creates `AVAILABLE` batches for accepted stock and `QUARANTINED` batches for rejected stock, records `PURCHASE_RECEIPT`/`QUARANTINE` movements, and generates `supplier_invoices` for accepted cost.

## 12. Batch Inventory Architecture
- `medicine_batches` tracks `AVAILABLE`, `QUARANTINED`, `EXPIRED`, `RECALLED`, `DAMAGED`, and `DEPLETED` statuses with `CHECK (available_qty >= 0 AND available_qty <= received_qty)`.
- `PharmacyCatalogRepository.syncMedicineStockQty` keeps `medicines.stock_qty` synchronized with sellable non-expired `AVAILABLE` batches.

## 13. FEFO Dispensing Workflow
- `BillingService.allocateFefoAndDeduct` locks `medicines` and eligible `medicine_batches` (`ORDER BY expiry_date ASC, batch_id ASC FOR UPDATE`), enforces `prescription_required` confirmation, allocates across multiple batches when needed, records `invoice_batch_allocations` and `PHARMACY_SALE` `stock_movements`, and rolls back atomically on any invoice failure.

## 14. Medicine Return Workflow
- `PharmacyInventoryRepository.processPatientReturn` verifies original `invoice_batch_allocations` sold quantity, blocks over-returns/duplicates, and defaults returned items to a `QUARANTINED` batch (`restocked = FALSE`). Restocking is permitted only when authorized (`APPROVE_STOCK_ADJUSTMENT`), `inspectionOutcome == INTACT_SEALED`, and batch is non-expired/non-recalled/non-damaged.
- `processSupplierReturn` deducts `available_qty`, logs `SUPPLIER_RETURN`, and credits open `supplier_invoices` when purchase cost is known.

## 15. Stock Adjustment Controls
- Maker-checker workflow in `stock_adjustments`: `requestStockAdjustment` -> `decideStockAdjustment` (blocks self-approval `requested_by == approver`) -> `executeStockAdjustment` (blocks duplicate execution, updates batch + `STOCK_ADJUSTMENT` movement + `syncMedicineStockQty` + audit atomically).

## 16. Financial Integration
- Integrated with `BillingService`, `InvoiceRepository`, `FinancialApprovalService`, and `supplier_invoices`/`supplier_payments`.
- Financial refunds do not auto-restock medicines.

## 17. Pharmacy Reporting Formulas
- **Inventory Purchase Cost Valuation:** `SUM(available_qty * COALESCE(purchase_unit_cost, 0))`; sets `costValuationIncomplete = TRUE` if any active batch has `purchase_unit_cost IS NULL`.
- **Retail Stock Value:** `SUM(available_qty * selling_unit_price)`.
- **Known COGS & Gross Margin:** `SUM(allocation.quantity * allocation.unit_cost)` and `pharmacySalesRevenue - knownCOGS`; sets `marginIncomplete = TRUE` when historical cost data is absent.

## 18. Permission Matrix
- `ADMIN`: All permissions (`EnumSet.allOf(Permission.class)`).
- `PHARMACIST`: `VIEW_PHARMACY_CATALOG`, `MANAGE_MEDICINE_CATALOG`, `MANAGE_SUPPLIERS`, `CREATE_PURCHASE_ORDER`, `RECEIVE_GOODS`, `DISPENSE_MEDICINE`, `REQUEST_STOCK_ADJUSTMENT`, `PROCESS_MEDICINE_RETURN`, `PROCESS_SUPPLIER_RETURN`, `VIEW_PHARMACY_REPORTS`, `CREATE_INVOICE`, `VIEW_INVOICE`, `PHARMACY_ALERTS`.
- `BILLING`: `VIEW_PHARMACY_CATALOG`, `VIEW_PHARMACY_REPORTS` (no stock mutation).
- `RECEPTION` & `DOCTOR`: `VIEW_PHARMACY_CATALOG`.

## 19. Audit Protections
- 19 Phase 17 `AuditAction` events recorded atomically inside database transactions (`AuditRepository.insert(conn, ...)`), with no `DELETE`/`TRUNCATE` rights for `careplus_app`.

## 20. Exact Automated Test Results
- **Offline Unit & Security Suite (`HMS_RUN_DB_TESTS=false mvn clean test`):**
  - `Tests run: 155, Failures: 0, Errors: 0, Skipped: 12` (`CarePlusConcurrencyIntegrationTest` and `Phase17PharmacyIntegrationTest` skipped when `HMS_RUN_DB_TESTS=false`) — **BUILD SUCCESS** (143 offline tests passed).

## 21. Isolated Database Integration Results
- Executed on fresh `hms_cmd_test` (restored from `backups/pre_phase17_hms_cmd_manual.sql` + `V17_1__...sql`) under `careplus_app`:
  - `CarePlusConcurrencyIntegrationTest`: **Tests run: 6, Failures: 0, Errors: 0, Skipped: 0**
  - `Phase17PharmacyIntegrationTest`: **Tests run: 6, Failures: 0, Errors: 0, Skipped: 0** (covering legacy reconciliation, PO/GRN/duplicate-invoice/expired-rejection, FEFO multi-batch + Rx guard, patient return quarantine + supplier return, 6-thread concurrent FEFO overselling prevention, stock adjustment maker-checker, and Phase 16 concurrent refund execution).
  - Combined: **Tests run: 12, Failures: 0, Errors: 0, Skipped: 0 — BUILD SUCCESS**.
  - Temporary `hms_cmd_test` dropped; `hms_cmd_manual` verified intact (`inv_cnt = 3, billed = 691.00, paid = 691.00`, `medicines` stock `120, 58, 8`).

## 22. Remaining Limitations
- Clinical e-prescribing order entry is not yet implemented; prescription-required medicines enforce an explicit clinical confirmation guard prior to dispensing.
- Advanced IPD bed/ward/discharge medication charting remains scoped for Phase 18.

## 23. Manual Verification Checklist
1. Launch `./start.sh`, log in as `PHARMACIST`, open `[23] Pharmacy & Inventory Management`.
2. Search medicines (`[2]`), inspect batch stock (`[3]`), create PO (`[5]`), approve as `ADMIN` (`[7]`), receive GRN (`[8]`), dispense via FEFO (`[10]`), and inspect `[11]` movement history & `[20]` valuation/margin report.

## 24. Rollback Instructions
- Restore `hms_cmd_manual` from `backups/pre_phase17_hms_cmd_manual.sql` if needed, and restore `.before-phase17` source backups.
