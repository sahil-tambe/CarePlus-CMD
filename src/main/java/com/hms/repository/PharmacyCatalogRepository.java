package com.hms.repository;

import com.hms.config.DatabaseConfig;
import com.hms.exception.DatabaseException;
import com.hms.exception.ResourceNotFoundException;
import com.hms.exception.ValidationException;
import com.hms.model.*;

import java.math.BigDecimal;
import java.sql.*;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

public class PharmacyCatalogRepository {

    public List<String> findActiveCategories(int branchId) {
        String sql = "SELECT category_name FROM medicine_categories WHERE branch_id = ? AND is_active = TRUE ORDER BY category_name";
        List<String> list = new ArrayList<>();
        try (Connection conn = DatabaseConfig.getConnection();
                PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, branchId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) list.add(rs.getString("category_name"));
            }
            return list;
        } catch (SQLException e) {
            throw new DatabaseException("Failed to load medicine categories.", e);
        }
    }

    public void addCategory(int branchId, String categoryName, String description) {
        String sql = """
                INSERT INTO medicine_categories (branch_id, category_name, description)
                VALUES (?, ?, ?)
                ON CONFLICT (branch_id, category_name) DO UPDATE SET is_active = TRUE, description = COALESCE(EXCLUDED.description, medicine_categories.description)
                """;
        try (Connection conn = DatabaseConfig.getConnection();
                PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, branchId);
            ps.setString(2, categoryName.trim());
            if (description == null || description.isBlank()) ps.setNull(3, Types.VARCHAR);
            else ps.setString(3, description.trim());
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new DatabaseException("Failed to save medicine category.", e);
        }
    }

    public Medicine createMedicine(Medicine m, User actor, AuditRepository auditRepo) {
        String sql = """
                INSERT INTO medicines (
                    branch_id, sku_code, name, generic_name, brand_name, manufacturer,
                    category, dosage_strength, dosage_form, package_size, unit_of_measurement,
                    storage_requirements, barcode, unit_price, stock_qty, reorder_level,
                    prescription_required, is_active
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 0, ?, ?, ?)
                RETURNING medicine_id, created_at, updated_at
                """;
        try (Connection conn = DatabaseConfig.getConnection()) {
            conn.setAutoCommit(false);
            try {
                try (PreparedStatement ps = conn.prepareStatement(sql)) {
                    ps.setInt(1, m.getBranchId());
                    ps.setString(2, m.getSkuCode().trim());
                    ps.setString(3, m.getName().trim());
                    setNullable(ps, 4, m.getGenericName());
                    setNullable(ps, 5, m.getBrandName());
                    setNullable(ps, 6, m.getManufacturer());
                    setNullable(ps, 7, m.getCategory());
                    setNullable(ps, 8, m.getDosageStrength());
                    setNullable(ps, 9, m.getDosageForm());
                    setNullable(ps, 10, m.getPackageSize());
                    ps.setString(11, m.getUnitOfMeasurement() == null || m.getUnitOfMeasurement().isBlank() ? "UNIT" : m.getUnitOfMeasurement().trim());
                    setNullable(ps, 12, m.getStorageRequirements());
                    setNullable(ps, 13, m.getBarcode());
                    ps.setBigDecimal(14, m.getUnitPrice());
                    ps.setInt(15, m.getReorderLevel());
                    ps.setBoolean(16, m.isPrescriptionRequired());
                    ps.setBoolean(17, m.isActive());
                    try (ResultSet rs = ps.executeQuery()) {
                        if (rs.next()) {
                            m.setMedicineId(rs.getInt("medicine_id"));
                            m.setCreatedAt(rs.getTimestamp("created_at").toLocalDateTime());
                            m.setUpdatedAt(rs.getTimestamp("updated_at").toLocalDateTime());
                        }
                    }
                }
                if (auditRepo != null && actor != null) {
                    auditRepo.insert(conn, m.getBranchId(), actor.getUserId(), actor.getUsername(),
                            AuditAction.MEDICINE_REGISTERED.name(), "MEDICINE", String.valueOf(m.getMedicineId()),
                            AuditOutcome.SUCCESS, "sku=" + m.getSkuCode() + ",name=" + m.getName());
                }
                conn.commit();
                return m;
            } catch (SQLException | RuntimeException e) {
                conn.rollback();
                if (e instanceof SQLException sqlEx && "23505".equals(sqlEx.getSQLState())) {
                    throw new ValidationException("Duplicate medicine SKU code or barcode.");
                }
                throw e;
            } finally {
                conn.setAutoCommit(true);
            }
        } catch (SQLException e) {
            throw new DatabaseException("Failed to register medicine.", e);
        }
    }

    public Medicine updateMedicine(Medicine m, boolean priceChanged, User actor, AuditRepository auditRepo) {
        String sql = """
                UPDATE medicines
                SET name = ?, generic_name = ?, brand_name = ?, manufacturer = ?,
                    category = ?, dosage_strength = ?, dosage_form = ?, package_size = ?,
                    unit_of_measurement = ?, storage_requirements = ?, barcode = ?,
                    unit_price = ?, reorder_level = ?, prescription_required = ?,
                    is_active = ?, updated_at = CURRENT_TIMESTAMP
                WHERE medicine_id = ? AND branch_id = ?
                RETURNING updated_at
                """;
        try (Connection conn = DatabaseConfig.getConnection()) {
            conn.setAutoCommit(false);
            try {
                try (PreparedStatement ps = conn.prepareStatement(sql)) {
                    ps.setString(1, m.getName().trim());
                    setNullable(ps, 2, m.getGenericName());
                    setNullable(ps, 3, m.getBrandName());
                    setNullable(ps, 4, m.getManufacturer());
                    setNullable(ps, 5, m.getCategory());
                    setNullable(ps, 6, m.getDosageStrength());
                    setNullable(ps, 7, m.getDosageForm());
                    setNullable(ps, 8, m.getPackageSize());
                    ps.setString(9, m.getUnitOfMeasurement() == null || m.getUnitOfMeasurement().isBlank() ? "UNIT" : m.getUnitOfMeasurement().trim());
                    setNullable(ps, 10, m.getStorageRequirements());
                    setNullable(ps, 11, m.getBarcode());
                    ps.setBigDecimal(12, m.getUnitPrice());
                    ps.setInt(13, m.getReorderLevel());
                    ps.setBoolean(14, m.isPrescriptionRequired());
                    ps.setBoolean(15, m.isActive());
                    ps.setInt(16, m.getMedicineId());
                    ps.setInt(17, m.getBranchId());
                    try (ResultSet rs = ps.executeQuery()) {
                        if (!rs.next()) throw new ResourceNotFoundException("Medicine not found.");
                        m.setUpdatedAt(rs.getTimestamp("updated_at").toLocalDateTime());
                    }
                }
                if (auditRepo != null && actor != null) {
                    auditRepo.insert(conn, m.getBranchId(), actor.getUserId(), actor.getUsername(),
                            priceChanged ? AuditAction.MEDICINE_PRICE_UPDATED.name() : AuditAction.MEDICINE_UPDATED.name(),
                            "MEDICINE", String.valueOf(m.getMedicineId()),
                            AuditOutcome.SUCCESS, "price=" + m.getUnitPrice() + ",active=" + m.isActive());
                }
                conn.commit();
                return m;
            } catch (SQLException | RuntimeException e) {
                conn.rollback();
                if (e instanceof SQLException sqlEx && "23505".equals(sqlEx.getSQLState())) {
                    throw new ValidationException("Duplicate barcode assigned to another medicine.");
                }
                throw e;
            } finally {
                conn.setAutoCommit(true);
            }
        } catch (SQLException e) {
            throw new DatabaseException("Failed to update medicine.", e);
        }
    }

    public List<Medicine> searchMedicines(int branchId, String keyword, boolean includeInactive) {
        String pattern = keyword == null || keyword.isBlank() ? "%" : "%" + keyword.trim() + "%";
        String sql = """
                SELECT * FROM medicines
                WHERE branch_id = ?
                  AND (? OR is_active = TRUE)
                  AND (
                    LOWER(name) LIKE LOWER(?)
                    OR LOWER(COALESCE(generic_name, '')) LIKE LOWER(?)
                    OR LOWER(COALESCE(brand_name, '')) LIKE LOWER(?)
                    OR LOWER(sku_code) LIKE LOWER(?)
                    OR LOWER(COALESCE(manufacturer, '')) LIKE LOWER(?)
                    OR LOWER(COALESCE(barcode, '')) LIKE LOWER(?)
                  )
                ORDER BY name ASC, medicine_id ASC
                """;
        List<Medicine> list = new ArrayList<>();
        try (Connection conn = DatabaseConfig.getConnection();
                PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, branchId);
            ps.setBoolean(2, includeInactive);
            for (int i = 3; i <= 8; i++) ps.setString(i, pattern);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) list.add(mapMedicine(rs));
            }
            return list;
        } catch (SQLException e) {
            throw new DatabaseException("Failed to search medicines.", e);
        }
    }

    public Optional<Medicine> findMedicineById(int branchId, int medicineId) {
        String sql = "SELECT * FROM medicines WHERE branch_id = ? AND medicine_id = ?";
        try (Connection conn = DatabaseConfig.getConnection();
                PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, branchId);
            ps.setInt(2, medicineId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(mapMedicine(rs)) : Optional.empty();
            }
        } catch (SQLException e) {
            throw new DatabaseException("Failed to load medicine.", e);
        }
    }

    public Supplier createSupplier(Supplier s, User actor, AuditRepository auditRepo) {
        String sql = """
                INSERT INTO suppliers (
                    branch_id, supplier_code, business_name, contact_person, contact_number,
                    email, business_address, gstin, licence_reference, payment_terms, is_active
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                RETURNING supplier_id, created_at, updated_at
                """;
        try (Connection conn = DatabaseConfig.getConnection()) {
            conn.setAutoCommit(false);
            try {
                try (PreparedStatement ps = conn.prepareStatement(sql)) {
                    ps.setInt(1, s.getBranchId());
                    ps.setString(2, s.getSupplierCode().trim().toUpperCase());
                    ps.setString(3, s.getBusinessName().trim());
                    setNullable(ps, 4, s.getContactPerson());
                    ps.setString(5, s.getContactNumber().trim());
                    setNullable(ps, 6, s.getEmail());
                    setNullable(ps, 7, s.getBusinessAddress());
                    setNullable(ps, 8, s.getGstin());
                    setNullable(ps, 9, s.getLicenceReference());
                    setNullable(ps, 10, s.getPaymentTerms());
                    ps.setBoolean(11, s.isActive());
                    try (ResultSet rs = ps.executeQuery()) {
                        if (rs.next()) {
                            s.setSupplierId(rs.getInt("supplier_id"));
                            s.setCreatedAt(rs.getObject("created_at", java.time.OffsetDateTime.class));
                            s.setUpdatedAt(rs.getObject("updated_at", java.time.OffsetDateTime.class));
                        }
                    }
                }
                if (auditRepo != null && actor != null) {
                    auditRepo.insert(conn, s.getBranchId(), actor.getUserId(), actor.getUsername(),
                            AuditAction.SUPPLIER_REGISTERED.name(), "SUPPLIER", String.valueOf(s.getSupplierId()),
                            AuditOutcome.SUCCESS, "code=" + s.getSupplierCode() + ",name=" + s.getBusinessName());
                }
                conn.commit();
                return s;
            } catch (SQLException | RuntimeException e) {
                conn.rollback();
                if (e instanceof SQLException sqlEx && "23505".equals(sqlEx.getSQLState())) {
                    throw new ValidationException("Duplicate supplier code.");
                }
                throw e;
            } finally {
                conn.setAutoCommit(true);
            }
        } catch (SQLException e) {
            throw new DatabaseException("Failed to register supplier.", e);
        }
    }

    public Supplier updateSupplier(Supplier s, User actor, AuditRepository auditRepo) {
        String sql = """
                UPDATE suppliers
                SET business_name = ?, contact_person = ?, contact_number = ?, email = ?,
                    business_address = ?, gstin = ?, licence_reference = ?, payment_terms = ?,
                    is_active = ?, updated_at = CURRENT_TIMESTAMP
                WHERE supplier_id = ? AND branch_id = ?
                RETURNING updated_at
                """;
        try (Connection conn = DatabaseConfig.getConnection()) {
            conn.setAutoCommit(false);
            try {
                try (PreparedStatement ps = conn.prepareStatement(sql)) {
                    ps.setString(1, s.getBusinessName().trim());
                    setNullable(ps, 2, s.getContactPerson());
                    ps.setString(3, s.getContactNumber().trim());
                    setNullable(ps, 4, s.getEmail());
                    setNullable(ps, 5, s.getBusinessAddress());
                    setNullable(ps, 6, s.getGstin());
                    setNullable(ps, 7, s.getLicenceReference());
                    setNullable(ps, 8, s.getPaymentTerms());
                    ps.setBoolean(9, s.isActive());
                    ps.setInt(10, s.getSupplierId());
                    ps.setInt(11, s.getBranchId());
                    try (ResultSet rs = ps.executeQuery()) {
                        if (!rs.next()) throw new ResourceNotFoundException("Supplier not found.");
                        s.setUpdatedAt(rs.getObject("updated_at", java.time.OffsetDateTime.class));
                    }
                }
                if (auditRepo != null && actor != null) {
                    auditRepo.insert(conn, s.getBranchId(), actor.getUserId(), actor.getUsername(),
                            AuditAction.SUPPLIER_UPDATED.name(), "SUPPLIER", String.valueOf(s.getSupplierId()),
                            AuditOutcome.SUCCESS, "active=" + s.isActive());
                }
                conn.commit();
                return s;
            } catch (SQLException | RuntimeException e) {
                conn.rollback();
                throw e;
            } finally {
                conn.setAutoCommit(true);
            }
        } catch (SQLException e) {
            throw new DatabaseException("Failed to update supplier.", e);
        }
    }

    public List<Supplier> searchSuppliers(int branchId, String keyword, boolean includeInactive) {
        String pattern = keyword == null || keyword.isBlank() ? "%" : "%" + keyword.trim() + "%";
        String sql = """
                SELECT * FROM suppliers
                WHERE branch_id = ?
                  AND (? OR is_active = TRUE)
                  AND (LOWER(business_name) LIKE LOWER(?) OR LOWER(supplier_code) LIKE LOWER(?) OR LOWER(COALESCE(contact_person, '')) LIKE LOWER(?))
                ORDER BY business_name ASC
                """;
        List<Supplier> list = new ArrayList<>();
        try (Connection conn = DatabaseConfig.getConnection();
                PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, branchId);
            ps.setBoolean(2, includeInactive);
            ps.setString(3, pattern);
            ps.setString(4, pattern);
            ps.setString(5, pattern);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) list.add(mapSupplier(rs));
            }
            return list;
        } catch (SQLException e) {
            throw new DatabaseException("Failed to search suppliers.", e);
        }
    }

    public Optional<Supplier> findSupplierById(int branchId, int supplierId) {
        String sql = "SELECT * FROM suppliers WHERE branch_id = ? AND supplier_id = ?";
        try (Connection conn = DatabaseConfig.getConnection();
                PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, branchId);
            ps.setInt(2, supplierId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(mapSupplier(rs)) : Optional.empty();
            }
        } catch (SQLException e) {
            throw new DatabaseException("Failed to load supplier.", e);
        }
    }

    public List<MedicineBatch> findBatchesByMedicine(int branchId, int medicineId, boolean onlySellable) {
        String sql = onlySellable
                ? """
                  SELECT * FROM medicine_batches
                  WHERE branch_id = ? AND medicine_id = ?
                    AND status = 'AVAILABLE' AND available_qty > 0
                    AND NOT is_legacy_incomplete
                    AND expiry_date > CURRENT_DATE
                  ORDER BY expiry_date ASC, batch_id ASC
                  """
                : """
                  SELECT * FROM medicine_batches
                  WHERE branch_id = ? AND medicine_id = ?
                  ORDER BY expiry_date ASC NULLS LAST, batch_id ASC
                  """;
        List<MedicineBatch> list = new ArrayList<>();
        try (Connection conn = DatabaseConfig.getConnection();
                PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, branchId);
            ps.setInt(2, medicineId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) list.add(mapBatch(rs));
            }
            return list;
        } catch (SQLException e) {
            throw new DatabaseException("Failed to load medicine batches.", e);
        }
    }

    public Optional<MedicineBatch> findBatchById(int branchId, int batchId) {
        String sql = "SELECT * FROM medicine_batches WHERE branch_id = ? AND batch_id = ?";
        try (Connection conn = DatabaseConfig.getConnection();
                PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, branchId);
            ps.setInt(2, batchId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(mapBatch(rs)) : Optional.empty();
            }
        } catch (SQLException e) {
            throw new DatabaseException("Failed to load medicine batch.", e);
        }
    }

    public static void syncMedicineStockQty(Connection conn, int medicineId) throws SQLException {
        String markDepleted = """
                UPDATE medicine_batches
                SET status = 'DEPLETED', updated_at = CURRENT_TIMESTAMP
                WHERE medicine_id = ? AND status = 'AVAILABLE' AND available_qty = 0
                """;
        try (PreparedStatement ps = conn.prepareStatement(markDepleted)) {
            ps.setInt(1, medicineId);
            ps.executeUpdate();
        }
        String syncSql = """
                UPDATE medicines m
                SET stock_qty = COALESCE((
                        SELECT SUM(mb.available_qty)
                        FROM medicine_batches mb
                        WHERE mb.medicine_id = m.medicine_id
                          AND mb.status = 'AVAILABLE'
                          AND NOT mb.is_legacy_incomplete
                          AND mb.expiry_date > CURRENT_DATE
                    ), 0),
                    updated_at = CURRENT_TIMESTAMP
                WHERE m.medicine_id = ?
                """;
        try (PreparedStatement ps = conn.prepareStatement(syncSql)) {
            ps.setInt(1, medicineId);
            ps.executeUpdate();
        }
    }

    private void setNullable(PreparedStatement ps, int idx, String val) throws SQLException {
        if (val == null || val.isBlank()) ps.setNull(idx, Types.VARCHAR);
        else ps.setString(idx, val.trim());
    }

    public static Medicine mapMedicine(ResultSet rs) throws SQLException {
        Medicine m = new Medicine();
        m.setMedicineId(rs.getInt("medicine_id"));
        m.setBranchId(rs.getInt("branch_id"));
        m.setSkuCode(rs.getString("sku_code"));
        m.setName(rs.getString("name"));
        m.setGenericName(rs.getString("generic_name"));
        m.setBrandName(rs.getString("brand_name"));
        m.setManufacturer(rs.getString("manufacturer"));
        m.setCategory(rs.getString("category"));
        m.setDosageStrength(rs.getString("dosage_strength"));
        m.setDosageForm(rs.getString("dosage_form"));
        m.setPackageSize(rs.getString("package_size"));
        m.setUnitOfMeasurement(rs.getString("unit_of_measurement"));
        m.setStorageRequirements(rs.getString("storage_requirements"));
        m.setBarcode(rs.getString("barcode"));
        m.setBatchNo(rs.getString("batch_no"));
        Date exp = rs.getDate("expiry_date");
        if (exp != null) m.setExpiryDate(exp.toLocalDate());
        m.setUnitPrice(rs.getBigDecimal("unit_price"));
        m.setStockQty(rs.getInt("stock_qty"));
        m.setReorderLevel(rs.getInt("reorder_level"));
        m.setPrescriptionRequired(rs.getBoolean("prescription_required"));
        m.setActive(rs.getBoolean("is_active"));
        Timestamp c = rs.getTimestamp("created_at");
        if (c != null) m.setCreatedAt(c.toLocalDateTime());
        Timestamp u = rs.getTimestamp("updated_at");
        if (u != null) m.setUpdatedAt(u.toLocalDateTime());
        return m;
    }

    public static Supplier mapSupplier(ResultSet rs) throws SQLException {
        Supplier s = new Supplier();
        s.setSupplierId(rs.getInt("supplier_id"));
        s.setBranchId(rs.getInt("branch_id"));
        s.setSupplierCode(rs.getString("supplier_code"));
        s.setBusinessName(rs.getString("business_name"));
        s.setContactPerson(rs.getString("contact_person"));
        s.setContactNumber(rs.getString("contact_number"));
        s.setEmail(rs.getString("email"));
        s.setBusinessAddress(rs.getString("business_address"));
        s.setGstin(rs.getString("gstin"));
        s.setLicenceReference(rs.getString("licence_reference"));
        s.setPaymentTerms(rs.getString("payment_terms"));
        s.setActive(rs.getBoolean("is_active"));
        s.setCreatedAt(rs.getObject("created_at", java.time.OffsetDateTime.class));
        s.setUpdatedAt(rs.getObject("updated_at", java.time.OffsetDateTime.class));
        return s;
    }

    public static MedicineBatch mapBatch(ResultSet rs) throws SQLException {
        MedicineBatch b = new MedicineBatch();
        b.setBatchId(rs.getInt("batch_id"));
        b.setBranchId(rs.getInt("branch_id"));
        b.setMedicineId(rs.getInt("medicine_id"));
        b.setSupplierId(rs.getObject("supplier_id", Integer.class));
        b.setManufacturerBatchNo(rs.getString("manufacturer_batch_no"));
        Date mfg = rs.getDate("manufacturing_date");
        if (mfg != null) b.setManufacturingDate(mfg.toLocalDate());
        Date exp = rs.getDate("expiry_date");
        if (exp != null) b.setExpiryDate(exp.toLocalDate());
        b.setReceivedQty(rs.getInt("received_qty"));
        b.setAvailableQty(rs.getInt("available_qty"));
        b.setPurchaseUnitCost(rs.getBigDecimal("purchase_unit_cost"));
        b.setSellingUnitPrice(rs.getBigDecimal("selling_unit_price"));
        b.setMrp(rs.getBigDecimal("mrp"));
        Date rec = rs.getDate("received_date");
        if (rec != null) b.setReceivedDate(rec.toLocalDate());
        b.setStorageLocation(rs.getString("storage_location"));
        b.setStatus(BatchStatus.valueOf(rs.getString("status")));
        b.setLegacyIncomplete(rs.getBoolean("is_legacy_incomplete"));
        b.setQuarantineReason(rs.getString("quarantine_reason"));
        b.setCreatedAt(rs.getObject("created_at", java.time.OffsetDateTime.class));
        b.setUpdatedAt(rs.getObject("updated_at", java.time.OffsetDateTime.class));
        return b;
    }
}
