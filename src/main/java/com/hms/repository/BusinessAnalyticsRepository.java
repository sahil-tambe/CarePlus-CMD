package com.hms.repository;

import com.hms.config.DatabaseConfig;
import com.hms.model.CashFlowSummary;
import com.hms.model.OwnerDashboardSummary;
import com.hms.model.ProfitabilitySummary;
import com.hms.model.ReconciliationReport;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Connection;
import java.sql.Date;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;

/**
 * Read-only Business Intelligence, financial aggregation, and cross-module
 * reconciliation repository for CarePlus HMS Phase 20.
 */
public class BusinessAnalyticsRepository {

    public static final ZoneId HOSPITAL_ZONE = ZoneId.of("Asia/Kolkata");

    private static Timestamp startTs(LocalDate date) {
        return Timestamp.valueOf(date.atStartOfDay());
    }

    private static Timestamp endExclusiveTs(LocalDate date) {
        return Timestamp.valueOf(date.plusDays(1).atStartOfDay());
    }

    private static Timestamp startTstz(LocalDate date) {
        return Timestamp.from(date.atStartOfDay(HOSPITAL_ZONE).toInstant());
    }

    private static Timestamp endExclusiveTstz(LocalDate date) {
        return Timestamp.from(date.plusDays(1).atStartOfDay(HOSPITAL_ZONE).toInstant());
    }

    private static BigDecimal money(BigDecimal value) {
        return (value == null ? BigDecimal.ZERO : value).setScale(2, RoundingMode.HALF_UP);
    }

    public OwnerDashboardSummary getOwnerDashboard(LocalDate from, LocalDate to) throws SQLException {
        try (Connection conn = DatabaseConfig.getConnection()) {
            // 1. Invoice / Billing metrics for period (excluding CANCELLED/VOID)
            BigDecimal grossBilled = BigDecimal.ZERO;
            BigDecimal approvedDiscounts = BigDecimal.ZERO;
            BigDecimal creditNotes = BigDecimal.ZERO;
            BigDecimal waivedAmounts = BigDecimal.ZERO;
            BigDecimal adjustedBilled = BigDecimal.ZERO;
            long pharmacySalesTransactions = 0;

            String invoiceSql = """
                    SELECT
                        COALESCE(SUM(subtotal + COALESCE(tax_amount, 0)), 0) AS gross_billed,
                        COALESCE(SUM(COALESCE(discount, 0)), 0) AS discounts,
                        COALESCE(SUM(COALESCE(credit_note_amount, 0)), 0) AS credit_notes,
                        COALESCE(SUM(COALESCE(waived_amount, 0)), 0) AS waived_amounts,
                        COALESCE(SUM(GREATEST(total_amount - COALESCE(credit_note_amount, 0), 0)), 0) AS adjusted_billed
                    FROM invoices
                    WHERE COALESCE(status, '') NOT IN ('CANCELLED', 'VOID')
                      AND created_at >= ? AND created_at < ?
                    """;
            try (PreparedStatement ps = conn.prepareStatement(invoiceSql)) {
                ps.setTimestamp(1, startTs(from));
                ps.setTimestamp(2, endExclusiveTs(to));
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        grossBilled = money(rs.getBigDecimal("gross_billed"));
                        approvedDiscounts = money(rs.getBigDecimal("discounts"));
                        creditNotes = money(rs.getBigDecimal("credit_notes"));
                        waivedAmounts = money(rs.getBigDecimal("waived_amounts"));
                        adjustedBilled = money(rs.getBigDecimal("adjusted_billed"));
                    }
                }
            }

            // 2. Collections & verified refunds for period
            BigDecimal grossCollections = BigDecimal.ZERO;
            String paySql = """
                    SELECT COALESCE(SUM(amount), 0)
                    FROM payments
                    WHERE COALESCE(verification_status, 'VERIFIED') = 'VERIFIED'
                      AND created_at >= ? AND created_at < ?
                    """;
            try (PreparedStatement ps = conn.prepareStatement(paySql)) {
                ps.setTimestamp(1, startTs(from));
                ps.setTimestamp(2, endExclusiveTs(to));
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        grossCollections = money(rs.getBigDecimal(1));
                    }
                }
            }

            BigDecimal verifiedRefunds = BigDecimal.ZERO;
            String refSql = """
                    SELECT COALESCE(SUM(refund_amount), 0)
                    FROM refunds
                    WHERE COALESCE(verification_status, 'VERIFIED') = 'VERIFIED'
                      AND created_at >= ? AND created_at < ?
                    """;
            try (PreparedStatement ps = conn.prepareStatement(refSql)) {
                ps.setTimestamp(1, startTs(from));
                ps.setTimestamp(2, endExclusiveTs(to));
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        verifiedRefunds = money(rs.getBigDecimal(1));
                    }
                }
            }
            BigDecimal netCollections = money(grossCollections.subtract(verifiedRefunds));

            // 3. Point-in-time receivables, supplier AP, and unallocated IPD advances
            BigDecimal outstandingReceivables = BigDecimal.ZERO;
            String arSql = """
                    SELECT COALESCE(SUM(GREATEST(total_amount - COALESCE(credit_note_amount, 0) - COALESCE(paid_amount, 0), 0)), 0)
                    FROM invoices
                    WHERE COALESCE(status, '') NOT IN ('CANCELLED', 'VOID', 'PAID')
                    """;
            try (PreparedStatement ps = conn.prepareStatement(arSql); ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    outstandingReceivables = money(rs.getBigDecimal(1));
                }
            }

            BigDecimal supplierOutstanding = BigDecimal.ZERO;
            String apSql = """
                    SELECT COALESCE(SUM(GREATEST(total_amount - COALESCE(paid_amount, 0) - COALESCE(credit_amount, 0), 0)), 0)
                    FROM supplier_invoices
                    WHERE COALESCE(status, '') NOT IN ('CANCELLED', 'PAID')
                    """;
            try (PreparedStatement ps = conn.prepareStatement(apSql); ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    supplierOutstanding = money(rs.getBigDecimal(1));
                }
            }

            BigDecimal patientAdvancesHeld = BigDecimal.ZERO;
            String advSql = """
                    SELECT COALESCE(SUM(amount), 0)
                    FROM ipd_advances
                    WHERE status = 'UNALLOCATED'
                    """;
            try (PreparedStatement ps = conn.prepareStatement(advSql); ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    patientAdvancesHeld = money(rs.getBigDecimal(1));
                }
            }

            // 4. Operating expenses approved & expense payments made in period
            BigDecimal operatingExpensesApproved = BigDecimal.ZERO;
            String expSql = """
                    SELECT COALESCE(SUM(total_amount), 0)
                    FROM hospital_expenses
                    WHERE status IN ('APPROVED', 'PARTIALLY_PAID', 'PAID')
                      AND expense_date >= ? AND expense_date <= ?
                    """;
            try (PreparedStatement ps = conn.prepareStatement(expSql)) {
                ps.setDate(1, Date.valueOf(from));
                ps.setDate(2, Date.valueOf(to));
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        operatingExpensesApproved = money(rs.getBigDecimal(1));
                    }
                }
            }

            BigDecimal expensePaymentsMade = BigDecimal.ZERO;
            String expPaySql = """
                    SELECT COALESCE(SUM(amount), 0)
                    FROM expense_payments
                    WHERE payment_date >= ? AND payment_date <= ?
                    """;
            try (PreparedStatement ps = conn.prepareStatement(expPaySql)) {
                ps.setDate(1, Date.valueOf(from));
                ps.setDate(2, Date.valueOf(to));
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        expensePaymentsMade = money(rs.getBigDecimal(1));
                    }
                }
            }

            // 5. Operational metrics
            long totalRegisteredPatients = queryLong(conn, "SELECT COUNT(*) FROM patients WHERE is_active = TRUE");
            long newPatients = queryLongWithTs(conn,
                    "SELECT COUNT(*) FROM patients WHERE created_at >= ? AND created_at < ?",
                    startTs(from), endExclusiveTs(to));

            long opdAppointments = 0;
            long completedAppointments = 0;
            long cancelledAppointments = 0;
            String apptSql = """
                    SELECT
                        COUNT(*) AS total_cnt,
                        COUNT(*) FILTER (WHERE status = 'COMPLETED') AS comp_cnt,
                        COUNT(*) FILTER (WHERE status = 'CANCELLED') AS canc_cnt
                    FROM appointments
                    WHERE appointment_date >= ? AND appointment_date <= ?
                    """;
            try (PreparedStatement ps = conn.prepareStatement(apptSql)) {
                ps.setDate(1, Date.valueOf(from));
                ps.setDate(2, Date.valueOf(to));
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        opdAppointments = rs.getLong("total_cnt");
                        completedAppointments = rs.getLong("comp_cnt");
                        cancelledAppointments = rs.getLong("canc_cnt");
                    }
                }
            }

            long activeDoctors = queryLong(conn, "SELECT COUNT(*) FROM doctors WHERE is_active = TRUE");

            int availableBeds = 0;
            int occupiedBeds = 0;
            String bedSql = """
                    SELECT
                        COUNT(*) FILTER (WHERE status = 'AVAILABLE' AND COALESCE(is_active, TRUE) = TRUE) AS avail_cnt,
                        COUNT(*) FILTER (WHERE status = 'OCCUPIED' AND COALESCE(is_active, TRUE) = TRUE) AS occ_cnt
                    FROM beds
                    """;
            try (PreparedStatement ps = conn.prepareStatement(bedSql); ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    availableBeds = rs.getInt("avail_cnt");
                    occupiedBeds = rs.getInt("occ_cnt");
                }
            }
            int totalActiveBeds = availableBeds + occupiedBeds;
            BigDecimal occupancyRate = totalActiveBeds == 0
                    ? BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP)
                    : BigDecimal.valueOf(occupiedBeds * 100.0 / totalActiveBeds).setScale(2, RoundingMode.HALF_UP);

            long admissionsCount = queryLongWithTs(conn,
                    "SELECT COUNT(*) FROM ipd_admissions WHERE admitted_at >= ? AND admitted_at < ?",
                    startTs(from), endExclusiveTs(to));
            long dischargesCount = queryLongWithTs(conn,
                    "SELECT COUNT(*) FROM ipd_admissions WHERE discharged_at >= ? AND discharged_at < ?",
                    startTs(from), endExclusiveTs(to));

            long labOrdersCount = queryLongWithTs(conn,
                    "SELECT COUNT(*) FROM lab_orders WHERE ordered_at >= ? AND ordered_at < ?",
                    startTstz(from), endExclusiveTstz(to));
            long releasedLabReports = queryLongWithTs(conn,
                    "SELECT COUNT(DISTINCT order_id) FROM lab_results WHERE status = 'RELEASED' AND released_at >= ? AND released_at < ?",
                    startTstz(from), endExclusiveTstz(to));

            String pharmTxSql = """
                    SELECT COUNT(DISTINCT i.invoice_id)
                    FROM invoices i
                    JOIN invoice_items ii ON ii.invoice_id = i.invoice_id
                    WHERE COALESCE(i.status, '') NOT IN ('CANCELLED', 'VOID')
                      AND UPPER(COALESCE(ii.item_type, '')) = 'MEDICINE'
                      AND i.created_at >= ? AND i.created_at < ?
                    """;
            pharmacySalesTransactions = queryLongWithTs(conn, pharmTxSql, startTs(from), endExclusiveTs(to));

            int lowStockCount = (int) queryLong(conn,
                    "SELECT COUNT(*) FROM medicines WHERE COALESCE(is_active, TRUE) = TRUE AND stock_qty <= reorder_level");
            int nearExpiryDays = (int) queryLong(conn,
                    "SELECT COALESCE(MAX(threshold_days_2), 30) FROM pharmacy_alert_config");
            int nearExpiryCount = 0;
            String expBatchSql = """
                    SELECT COUNT(*)
                    FROM medicine_batches
                    WHERE available_qty > 0
                      AND status = 'ACTIVE'
                      AND expiry_date <= CURRENT_DATE + (? * INTERVAL '1 day')
                    """;
            try (PreparedStatement ps = conn.prepareStatement(expBatchSql)) {
                ps.setInt(1, nearExpiryDays);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        nearExpiryCount = rs.getInt(1);
                    }
                }
            }

            return new OwnerDashboardSummary(
                    from, to,
                    grossBilled, approvedDiscounts, creditNotes, waivedAmounts, adjustedBilled,
                    grossCollections, verifiedRefunds, netCollections,
                    outstandingReceivables, operatingExpensesApproved, expensePaymentsMade,
                    supplierOutstanding, patientAdvancesHeld,
                    totalRegisteredPatients, newPatients,
                    opdAppointments, completedAppointments, cancelledAppointments,
                    activeDoctors, availableBeds, occupiedBeds, occupancyRate,
                    admissionsCount, dischargesCount,
                    labOrdersCount, releasedLabReports,
                    pharmacySalesTransactions, lowStockCount, nearExpiryCount
            );
        }
    }

    public CashFlowSummary getCashFlowSummary(LocalDate from, LocalDate to) throws SQLException {
        try (Connection conn = DatabaseConfig.getConnection()) {
            BigDecimal verifiedCollections = BigDecimal.ZERO;
            BigDecimal cashCollections = BigDecimal.ZERO;
            BigDecimal digitalCollections = BigDecimal.ZERO;

            String paySql = """
                    SELECT
                        COALESCE(SUM(amount), 0) AS total_coll,
                        COALESCE(SUM(amount) FILTER (WHERE UPPER(payment_mode) = 'CASH'), 0) AS cash_coll,
                        COALESCE(SUM(amount) FILTER (WHERE UPPER(payment_mode) <> 'CASH'), 0) AS digital_coll
                    FROM payments
                    WHERE COALESCE(verification_status, 'VERIFIED') = 'VERIFIED'
                      AND created_at >= ? AND created_at < ?
                    """;
            try (PreparedStatement ps = conn.prepareStatement(paySql)) {
                ps.setTimestamp(1, startTs(from));
                ps.setTimestamp(2, endExclusiveTs(to));
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        verifiedCollections = money(rs.getBigDecimal("total_coll"));
                        cashCollections = money(rs.getBigDecimal("cash_coll"));
                        digitalCollections = money(rs.getBigDecimal("digital_coll"));
                    }
                }
            }

            BigDecimal advancesReceived = BigDecimal.ZERO;
            String advSql = """
                    SELECT COALESCE(SUM(amount), 0)
                    FROM ipd_advances
                    WHERE status <> 'CANCELLED'
                      AND created_at >= ? AND created_at < ?
                    """;
            try (PreparedStatement ps = conn.prepareStatement(advSql)) {
                ps.setTimestamp(1, startTstz(from));
                ps.setTimestamp(2, endExclusiveTstz(to));
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        advancesReceived = money(rs.getBigDecimal(1));
                    }
                }
            }

            BigDecimal verifiedRefunds = BigDecimal.ZERO;
            String refSql = """
                    SELECT COALESCE(SUM(refund_amount), 0)
                    FROM refunds
                    WHERE COALESCE(verification_status, 'VERIFIED') = 'VERIFIED'
                      AND created_at >= ? AND created_at < ?
                    """;
            try (PreparedStatement ps = conn.prepareStatement(refSql)) {
                ps.setTimestamp(1, startTs(from));
                ps.setTimestamp(2, endExclusiveTs(to));
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        verifiedRefunds = money(rs.getBigDecimal(1));
                    }
                }
            }

            BigDecimal supplierOutflow = BigDecimal.ZERO;
            String supSql = """
                    SELECT COALESCE(SUM(amount), 0)
                    FROM supplier_payments
                    WHERE payment_date >= ? AND payment_date <= ?
                    """;
            try (PreparedStatement ps = conn.prepareStatement(supSql)) {
                ps.setDate(1, Date.valueOf(from));
                ps.setDate(2, Date.valueOf(to));
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        supplierOutflow = money(rs.getBigDecimal(1));
                    }
                }
            }

            BigDecimal expenseOutflow = BigDecimal.ZERO;
            String expSql = """
                    SELECT COALESCE(SUM(amount), 0)
                    FROM expense_payments
                    WHERE payment_date >= ? AND payment_date <= ?
                    """;
            try (PreparedStatement ps = conn.prepareStatement(expSql)) {
                ps.setDate(1, Date.valueOf(from));
                ps.setDate(2, Date.valueOf(to));
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        expenseOutflow = money(rs.getBigDecimal(1));
                    }
                }
            }

            BigDecimal netMovement = money(
                    verifiedCollections.add(advancesReceived)
                            .subtract(verifiedRefunds)
                            .subtract(supplierOutflow)
                            .subtract(expenseOutflow)
            );

            return new CashFlowSummary(
                    from, to,
                    verifiedCollections, cashCollections, digitalCollections,
                    advancesReceived, verifiedRefunds,
                    supplierOutflow, expenseOutflow, netMovement
            );
        }
    }

    public ProfitabilitySummary getProfitabilitySummary(LocalDate from, LocalDate to) throws SQLException {
        try (Connection conn = DatabaseConfig.getConnection()) {
            BigDecimal adjustedIncome = BigDecimal.ZERO;
            String incSql = """
                    SELECT COALESCE(SUM(GREATEST(total_amount - COALESCE(credit_note_amount, 0), 0)), 0)
                    FROM invoices
                    WHERE COALESCE(status, '') NOT IN ('CANCELLED', 'VOID')
                      AND created_at >= ? AND created_at < ?
                    """;
            try (PreparedStatement ps = conn.prepareStatement(incSql)) {
                ps.setTimestamp(1, startTs(from));
                ps.setTimestamp(2, endExclusiveTs(to));
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        adjustedIncome = money(rs.getBigDecimal(1));
                    }
                }
            }

            BigDecimal knownCogs = BigDecimal.ZERO;
            boolean cogsIncomplete = false;
            String cogsSql = """
                    SELECT
                        COALESCE(SUM(CASE WHEN iba.unit_cost IS NOT NULL THEN iba.quantity * iba.unit_cost ELSE 0 END), 0) AS known_cogs,
                        COUNT(*) FILTER (WHERE iba.unit_cost IS NULL OR COALESCE(mb.is_legacy_incomplete, FALSE) = TRUE) AS incomplete_cnt
                    FROM invoice_batch_allocations iba
                    JOIN invoices i ON i.invoice_id = iba.invoice_id
                    LEFT JOIN medicine_batches mb ON mb.batch_id = iba.batch_id
                    WHERE COALESCE(i.status, '') NOT IN ('CANCELLED', 'VOID')
                      AND i.created_at >= ? AND i.created_at < ?
                    """;
            try (PreparedStatement ps = conn.prepareStatement(cogsSql)) {
                ps.setTimestamp(1, startTs(from));
                ps.setTimestamp(2, endExclusiveTs(to));
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        knownCogs = money(rs.getBigDecimal("known_cogs"));
                        cogsIncomplete = rs.getLong("incomplete_cnt") > 0;
                    }
                }
            }

            // Also check if medicine invoice items exist without batch allocation rows
            String unallocatedMedSql = """
                    SELECT COUNT(*)
                    FROM invoice_items ii
                    JOIN invoices i ON i.invoice_id = ii.invoice_id
                    LEFT JOIN invoice_batch_allocations iba ON iba.invoice_item_id = ii.item_id
                    WHERE COALESCE(i.status, '') NOT IN ('CANCELLED', 'VOID')
                      AND UPPER(COALESCE(ii.item_type, '')) = 'MEDICINE'
                      AND iba.allocation_id IS NULL
                      AND i.created_at >= ? AND i.created_at < ?
                    """;
            if (queryLongWithTs(conn, unallocatedMedSql, startTs(from), endExclusiveTs(to)) > 0) {
                cogsIncomplete = true;
            }

            BigDecimal operatingExpenses = BigDecimal.ZERO;
            String expSql = """
                    SELECT COALESCE(SUM(total_amount), 0)
                    FROM hospital_expenses
                    WHERE status IN ('APPROVED', 'PARTIALLY_PAID', 'PAID')
                      AND expense_date >= ? AND expense_date <= ?
                    """;
            try (PreparedStatement ps = conn.prepareStatement(expSql)) {
                ps.setDate(1, Date.valueOf(from));
                ps.setDate(2, Date.valueOf(to));
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        operatingExpenses = money(rs.getBigDecimal(1));
                    }
                }
            }

            BigDecimal pharmacySales = BigDecimal.ZERO;
            String pharmRevSql = """
                    SELECT COALESCE(SUM(ii.line_total), 0)
                    FROM invoice_items ii
                    JOIN invoices i ON i.invoice_id = ii.invoice_id
                    WHERE COALESCE(i.status, '') NOT IN ('CANCELLED', 'VOID')
                      AND UPPER(COALESCE(ii.item_type, '')) = 'MEDICINE'
                      AND i.created_at >= ? AND i.created_at < ?
                    """;
            try (PreparedStatement ps = conn.prepareStatement(pharmRevSql)) {
                ps.setTimestamp(1, startTs(from));
                ps.setTimestamp(2, endExclusiveTs(to));
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        pharmacySales = money(rs.getBigDecimal(1));
                    }
                }
            }

            BigDecimal pharmacyGrossMargin = money(pharmacySales.subtract(knownCogs));
            BigDecimal estimatedSurplus = money(adjustedIncome.subtract(knownCogs).subtract(operatingExpenses));
            String disclaimer = cogsIncomplete
                    ? "COGS/margin incomplete: legacy or unallocated medicine items without known unit_cost are excluded from COGS."
                    : "Estimated operating surplus/deficit based on adjusted billed income minus known COGS and approved operating expenses (accrual-approximation).";

            return new ProfitabilitySummary(
                    from, to,
                    adjustedIncome, knownCogs, cogsIncomplete,
                    operatingExpenses, estimatedSurplus,
                    pharmacySales, pharmacyGrossMargin, cogsIncomplete,
                    disclaimer
            );
        }
    }

    public List<String[]> getRevenueByChannel(LocalDate from, LocalDate to) throws SQLException {
        List<String[]> rows = new ArrayList<>();
        String sql = """
                SELECT
                    CASE
                        WHEN i.admission_id IS NOT NULL THEN 'IPD'
                        WHEN i.appointment_id IS NOT NULL THEN 'OPD'
                        WHEN EXISTS (SELECT 1 FROM lab_orders lo WHERE lo.invoice_id = i.invoice_id) THEN 'LAB'
                        WHEN EXISTS (SELECT 1 FROM invoice_items ii WHERE ii.invoice_id = i.invoice_id AND UPPER(COALESCE(ii.item_type,'')) = 'MEDICINE') THEN 'PHARMACY'
                        ELSE 'GENERAL'
                    END AS channel,
                    COUNT(*) AS inv_count,
                    COALESCE(SUM(i.subtotal + COALESCE(i.tax_amount, 0)), 0) AS gross_billed,
                    COALESCE(SUM(GREATEST(i.total_amount - COALESCE(i.credit_note_amount, 0), 0)), 0) AS net_billed,
                    COALESCE(SUM(COALESCE(i.paid_amount, 0)), 0) AS collected
                FROM invoices i
                WHERE COALESCE(i.status, '') NOT IN ('CANCELLED', 'VOID')
                  AND i.created_at >= ? AND i.created_at < ?
                GROUP BY channel
                ORDER BY net_billed DESC
                """;
        try (Connection conn = DatabaseConfig.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setTimestamp(1, startTs(from));
            ps.setTimestamp(2, endExclusiveTs(to));
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    rows.add(new String[]{
                            rs.getString("channel"),
                            String.valueOf(rs.getLong("inv_count")),
                            money(rs.getBigDecimal("gross_billed")).toPlainString(),
                            money(rs.getBigDecimal("net_billed")).toPlainString(),
                            money(rs.getBigDecimal("collected")).toPlainString()
                    });
                }
            }
        }
        return rows;
    }

    public List<String[]> getReceivablesAging() throws SQLException {
        List<String[]> rows = new ArrayList<>();
        String sql = """
                SELECT
                    i.invoice_no,
                    COALESCE(p.full_name, 'Unknown') AS patient_name,
                    i.status,
                    GREATEST(i.total_amount - COALESCE(i.credit_note_amount, 0), 0) AS net_amount,
                    COALESCE(i.paid_amount, 0) AS paid_amount,
                    GREATEST(i.total_amount - COALESCE(i.credit_note_amount, 0) - COALESCE(i.paid_amount, 0), 0) AS outstanding,
                    GREATEST(CURRENT_DATE - i.created_at::date, 0) AS age_days
                FROM invoices i
                LEFT JOIN patients p ON p.patient_id = i.patient_id
                WHERE COALESCE(i.status, '') NOT IN ('CANCELLED', 'VOID', 'PAID')
                  AND GREATEST(i.total_amount - COALESCE(i.credit_note_amount, 0) - COALESCE(i.paid_amount, 0), 0) > 0
                ORDER BY age_days DESC, outstanding DESC
                """;
        try (Connection conn = DatabaseConfig.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                int age = rs.getInt("age_days");
                String bucket = age <= 30 ? "0-30 days"
                        : age <= 60 ? "31-60 days"
                        : age <= 90 ? "61-90 days"
                        : "90+ days";
                rows.add(new String[]{
                        rs.getString("invoice_no"),
                        rs.getString("patient_name"),
                        rs.getString("status"),
                        money(rs.getBigDecimal("net_amount")).toPlainString(),
                        money(rs.getBigDecimal("paid_amount")).toPlainString(),
                        money(rs.getBigDecimal("outstanding")).toPlainString(),
                        String.valueOf(age),
                        bucket
                });
            }
        }
        return rows;
    }

    public List<String[]> getDepartmentPerformance(LocalDate from, LocalDate to) throws SQLException {
        List<String[]> rows = new ArrayList<>();
        String sql = """
                SELECT
                    d.name AS dept_name,
                    (SELECT COUNT(*) FROM ipd_admissions a
                     WHERE a.department_id = d.department_id
                       AND a.admitted_at >= ? AND a.admitted_at < ?) AS admissions_cnt,
                    (SELECT COUNT(*) FROM invoices i
                     WHERE i.department_id = d.department_id
                       AND COALESCE(i.status, '') NOT IN ('CANCELLED', 'VOID')
                       AND i.created_at >= ? AND i.created_at < ?) AS inv_cnt,
                    (SELECT COALESCE(SUM(GREATEST(i.total_amount - COALESCE(i.credit_note_amount, 0), 0)), 0)
                     FROM invoices i
                     WHERE i.department_id = d.department_id
                       AND COALESCE(i.status, '') NOT IN ('CANCELLED', 'VOID')
                       AND i.created_at >= ? AND i.created_at < ?) AS net_billed,
                    (SELECT COALESCE(SUM(he.total_amount), 0)
                     FROM hospital_expenses he
                     WHERE he.department_id = d.department_id
                       AND he.status IN ('APPROVED', 'PARTIALLY_PAID', 'PAID')
                       AND he.expense_date >= ? AND he.expense_date <= ?) AS approved_expenses
                FROM departments d
                WHERE d.is_active = TRUE
                ORDER BY net_billed DESC, d.name ASC
                """;
        try (Connection conn = DatabaseConfig.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            Timestamp tsFrom = startTs(from);
            Timestamp tsTo = endExclusiveTs(to);
            Date dFrom = Date.valueOf(from);
            Date dTo = Date.valueOf(to);
            ps.setTimestamp(1, tsFrom);
            ps.setTimestamp(2, tsTo);
            ps.setTimestamp(3, tsFrom);
            ps.setTimestamp(4, tsTo);
            ps.setTimestamp(5, tsFrom);
            ps.setTimestamp(6, tsTo);
            ps.setDate(7, dFrom);
            ps.setDate(8, dTo);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    rows.add(new String[]{
                            rs.getString("dept_name"),
                            String.valueOf(rs.getLong("admissions_cnt")),
                            String.valueOf(rs.getLong("inv_cnt")),
                            money(rs.getBigDecimal("net_billed")).toPlainString(),
                            money(rs.getBigDecimal("approved_expenses")).toPlainString()
                    });
                }
            }
        }
        return rows;
    }

    public List<String[]> getDoctorPerformance(LocalDate from, LocalDate to) throws SQLException {
        List<String[]> rows = new ArrayList<>();
        String sql = """
                SELECT
                    doc.full_name,
                    COALESCE(doc.specialization, '-') AS specialization,
                    (SELECT COUNT(*) FROM appointments a
                     WHERE a.doctor_id = doc.doctor_id
                       AND a.appointment_date >= ? AND a.appointment_date <= ?) AS total_appts,
                    (SELECT COUNT(*) FROM appointments a
                     WHERE a.doctor_id = doc.doctor_id
                       AND a.status = 'COMPLETED'
                       AND a.appointment_date >= ? AND a.appointment_date <= ?) AS completed_appts,
                    (SELECT COUNT(*) FROM lab_orders lo
                     WHERE lo.ordering_doctor_id = doc.doctor_id
                       AND lo.ordered_at >= ? AND lo.ordered_at < ?) AS lab_orders,
                    (SELECT COALESCE(SUM(GREATEST(i.total_amount - COALESCE(i.credit_note_amount, 0), 0)), 0)
                     FROM invoices i
                     JOIN appointments a ON a.appointment_id = i.appointment_id
                     WHERE a.doctor_id = doc.doctor_id
                       AND COALESCE(i.status, '') NOT IN ('CANCELLED', 'VOID')
                       AND i.created_at >= ? AND i.created_at < ?) AS opd_billed
                FROM doctors doc
                WHERE doc.is_active = TRUE
                ORDER BY opd_billed DESC, completed_appts DESC, doc.full_name ASC
                """;
        try (Connection conn = DatabaseConfig.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            Date dFrom = Date.valueOf(from);
            Date dTo = Date.valueOf(to);
            Timestamp tstzFrom = startTstz(from);
            Timestamp tstzTo = endExclusiveTstz(to);
            Timestamp tsFrom = startTs(from);
            Timestamp tsTo = endExclusiveTs(to);
            ps.setDate(1, dFrom);
            ps.setDate(2, dTo);
            ps.setDate(3, dFrom);
            ps.setDate(4, dTo);
            ps.setTimestamp(5, tstzFrom);
            ps.setTimestamp(6, tstzTo);
            ps.setTimestamp(7, tsFrom);
            ps.setTimestamp(8, tsTo);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    rows.add(new String[]{
                            rs.getString("full_name"),
                            rs.getString("specialization"),
                            String.valueOf(rs.getLong("total_appts")),
                            String.valueOf(rs.getLong("completed_appts")),
                            String.valueOf(rs.getLong("lab_orders")),
                            money(rs.getBigDecimal("opd_billed")).toPlainString()
                    });
                }
            }
        }
        return rows;
    }

    public List<String[]> getIpdAnalytics(LocalDate from, LocalDate to) throws SQLException {
        List<String[]> rows = new ArrayList<>();
        String sql = """
                SELECT
                    COALESCE(ward_name, 'General') AS ward_name,
                    COUNT(*) FILTER (WHERE COALESCE(is_active, TRUE) = TRUE) AS total_beds,
                    COUNT(*) FILTER (WHERE status = 'OCCUPIED' AND COALESCE(is_active, TRUE) = TRUE) AS occupied_beds,
                    COUNT(*) FILTER (WHERE status = 'AVAILABLE' AND COALESCE(is_active, TRUE) = TRUE) AS available_beds
                FROM beds
                GROUP BY COALESCE(ward_name, 'General')
                ORDER BY ward_name
                """;
        try (Connection conn = DatabaseConfig.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                long total = rs.getLong("total_beds");
                long occ = rs.getLong("occupied_beds");
                BigDecimal occPct = total == 0
                        ? BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP)
                        : BigDecimal.valueOf(occ * 100.0 / total).setScale(2, RoundingMode.HALF_UP);
                rows.add(new String[]{
                        rs.getString("ward_name"),
                        String.valueOf(total),
                        String.valueOf(occ),
                        String.valueOf(rs.getLong("available_beds")),
                        occPct.toPlainString() + "%"
                });
            }

            String alosSql = """
                    SELECT
                        COUNT(*) AS discharged_cnt,
                        COALESCE(AVG(EXTRACT(EPOCH FROM (discharged_at - admitted_at)) / 86400.0), 0) AS avg_days
                    FROM ipd_admissions
                    WHERE discharged_at IS NOT NULL
                      AND discharged_at >= ? AND discharged_at < ?
                    """;
            try (PreparedStatement aps = conn.prepareStatement(alosSql)) {
                aps.setTimestamp(1, startTs(from));
                aps.setTimestamp(2, endExclusiveTs(to));
                try (ResultSet ars = aps.executeQuery()) {
                    if (ars.next()) {
                        BigDecimal avgDays = BigDecimal.valueOf(ars.getDouble("avg_days")).setScale(2, RoundingMode.HALF_UP);
                        rows.add(new String[]{
                                "SUMMARY_ALOS",
                                String.valueOf(ars.getLong("discharged_cnt")),
                                "-",
                                "-",
                                avgDays.toPlainString() + " days"
                        });
                    }
                }
            }
        }
        return rows;
    }

    public List<String[]> getLabAnalytics(LocalDate from, LocalDate to) throws SQLException {
        List<String[]> rows = new ArrayList<>();
        String sql = """
                SELECT
                    lt.test_name,
                    COUNT(*) AS order_items_cnt,
                    COUNT(DISTINCT CASE WHEN lr.status = 'RELEASED' THEN lr.order_item_id END) AS released_cnt,
                    COALESCE(AVG(CASE WHEN lr.released_at IS NOT NULL
                                      THEN EXTRACT(EPOCH FROM (lr.released_at - lo.ordered_at)) / 3600.0
                                      ELSE NULL END), 0) AS avg_tat_hours
                FROM lab_order_items loi
                JOIN lab_orders lo ON lo.order_id = loi.order_id
                JOIN lab_tests lt ON lt.test_id = loi.test_id
                LEFT JOIN lab_results lr ON lr.order_item_id = loi.order_item_id AND lr.status = 'RELEASED'
                WHERE lo.ordered_at >= ? AND lo.ordered_at < ?
                GROUP BY lt.test_name
                ORDER BY order_items_cnt DESC, lt.test_name ASC
                """;
        try (Connection conn = DatabaseConfig.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setTimestamp(1, startTstz(from));
            ps.setTimestamp(2, endExclusiveTstz(to));
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    BigDecimal tat = BigDecimal.valueOf(rs.getDouble("avg_tat_hours")).setScale(2, RoundingMode.HALF_UP);
                    rows.add(new String[]{
                            rs.getString("test_name"),
                            String.valueOf(rs.getLong("order_items_cnt")),
                            String.valueOf(rs.getLong("released_cnt")),
                            tat.toPlainString() + " hrs"
                    });
                }
            }
        }
        return rows;
    }

    public ReconciliationReport runCrossModuleReconciliation() throws SQLException {
        List<String> discrepancies = new ArrayList<>();
        try (Connection conn = DatabaseConfig.getConnection()) {
            BigDecimal invoiceNetExpected = BigDecimal.ZERO;
            BigDecimal invoicePaidColumn = BigDecimal.ZERO;
            BigDecimal outstandingFromInvoices = BigDecimal.ZERO;
            String invSql = """
                    SELECT
                        COALESCE(SUM(GREATEST(total_amount - COALESCE(credit_note_amount, 0), 0)), 0) AS net_exp,
                        COALESCE(SUM(COALESCE(paid_amount, 0)), 0) AS paid_col,
                        COALESCE(SUM(GREATEST(total_amount - COALESCE(credit_note_amount, 0) - COALESCE(paid_amount, 0), 0)), 0) AS out_col
                    FROM invoices
                    WHERE COALESCE(status, '') NOT IN ('CANCELLED', 'VOID')
                    """;
            try (PreparedStatement ps = conn.prepareStatement(invSql); ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    invoiceNetExpected = money(rs.getBigDecimal("net_exp"));
                    invoicePaidColumn = money(rs.getBigDecimal("paid_col"));
                    outstandingFromInvoices = money(rs.getBigDecimal("out_col"));
                }
            }

            BigDecimal paymentsRecorded = BigDecimal.ZERO;
            String paySql = """
                    SELECT COALESCE(SUM(p.amount), 0)
                    FROM payments p
                    JOIN invoices i ON i.invoice_id = p.invoice_id
                    WHERE COALESCE(i.status, '') NOT IN ('CANCELLED', 'VOID')
                      AND COALESCE(p.verification_status, 'VERIFIED') = 'VERIFIED'
                    """;
            try (PreparedStatement ps = conn.prepareStatement(paySql); ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    paymentsRecorded = money(rs.getBigDecimal(1));
                }
            }

            // Note: invoices.paid_amount can include allocated IPD advances + direct payments; check per-invoice discrepancy if needed
            BigDecimal totalAdvancesCollected = BigDecimal.ZERO;
            BigDecimal totalAdvancesAllocated = BigDecimal.ZERO;
            String advSql = """
                    SELECT
                        COALESCE(SUM(amount) FILTER (WHERE status <> 'CANCELLED'), 0) AS collected,
                        COALESCE(SUM(amount) FILTER (WHERE status = 'ALLOCATED'), 0) AS allocated
                    FROM ipd_advances
                    """;
            try (PreparedStatement ps = conn.prepareStatement(advSql); ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    totalAdvancesCollected = money(rs.getBigDecimal("collected"));
                    totalAdvancesAllocated = money(rs.getBigDecimal("allocated"));
                }
            }

            BigDecimal calculatedOutstanding = money(invoiceNetExpected.subtract(invoicePaidColumn));
            if (calculatedOutstanding.compareTo(outstandingFromInvoices) != 0) {
                discrepancies.add("Invoice net-minus-paid (" + calculatedOutstanding + ") differs from per-invoice outstanding sum (" + outstandingFromInvoices + ") due to overpayments/rounding.");
            }

            BigDecimal expectedPaidWithAdvances = money(paymentsRecorded.add(totalAdvancesAllocated));
            if (invoicePaidColumn.compareTo(expectedPaidWithAdvances) != 0) {
                discrepancies.add("Invoice paid_amount (" + invoicePaidColumn + ") differs from verified payments + allocated IPD advances (" + expectedPaidWithAdvances + ").");
            }

            BigDecimal supInvoiced = BigDecimal.ZERO;
            BigDecimal supPaidCredited = BigDecimal.ZERO;
            BigDecimal supOutstanding = BigDecimal.ZERO;
            String supSql = """
                    SELECT
                        COALESCE(SUM(total_amount), 0) AS invoiced,
                        COALESCE(SUM(COALESCE(paid_amount, 0) + COALESCE(credit_amount, 0)), 0) AS settled,
                        COALESCE(SUM(GREATEST(total_amount - COALESCE(paid_amount, 0) - COALESCE(credit_amount, 0), 0)), 0) AS outstanding
                    FROM supplier_invoices
                    WHERE COALESCE(status, '') <> 'CANCELLED'
                    """;
            try (PreparedStatement ps = conn.prepareStatement(supSql); ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    supInvoiced = money(rs.getBigDecimal("invoiced"));
                    supPaidCredited = money(rs.getBigDecimal("settled"));
                    supOutstanding = money(rs.getBigDecimal("outstanding"));
                }
            }

            BigDecimal expObligations = BigDecimal.ZERO;
            BigDecimal expPaid = BigDecimal.ZERO;
            String expSql = """
                    SELECT
                        COALESCE(SUM(total_amount), 0) AS obligations,
                        COALESCE(SUM(paid_amount), 0) AS paid
                    FROM hospital_expenses
                    WHERE status IN ('APPROVED', 'PARTIALLY_PAID', 'PAID')
                    """;
            try (PreparedStatement ps = conn.prepareStatement(expSql); ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    expObligations = money(rs.getBigDecimal("obligations"));
                    expPaid = money(rs.getBigDecimal("paid"));
                }
            }

            BigDecimal expPaymentRowsSum = BigDecimal.ZERO;
            try (PreparedStatement ps = conn.prepareStatement("SELECT COALESCE(SUM(amount), 0) FROM expense_payments");
                 ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    expPaymentRowsSum = money(rs.getBigDecimal(1));
                }
            }
            if (expPaid.compareTo(expPaymentRowsSum) != 0) {
                discrepancies.add("hospital_expenses.paid_amount (" + expPaid + ") != sum(expense_payments.amount) (" + expPaymentRowsSum + ").");
            }

            int batchMismatches = (int) queryLong(conn, """
                    SELECT COUNT(*)
                    FROM medicines m
                    LEFT JOIN (
                        SELECT medicine_id, COALESCE(SUM(available_qty), 0) AS batch_sum
                        FROM medicine_batches
                        WHERE status = 'ACTIVE'
                        GROUP BY medicine_id
                    ) b ON b.medicine_id = m.medicine_id
                    WHERE COALESCE(m.is_active, TRUE) = TRUE
                      AND m.stock_qty <> COALESCE(b.batch_sum, 0)
                      AND EXISTS (SELECT 1 FROM medicine_batches mb WHERE mb.medicine_id = m.medicine_id)
                    """);
            if (batchMismatches > 0) {
                discrepancies.add("Found " + batchMismatches + " medicine(s) whose stock_qty differs from ACTIVE medicine_batches available_qty.");
            }

            return new ReconciliationReport(
                    invoiceNetExpected,
                    paymentsRecorded,
                    calculatedOutstanding,
                    outstandingFromInvoices,
                    totalAdvancesCollected,
                    totalAdvancesAllocated,
                    supInvoiced,
                    supPaidCredited,
                    supOutstanding,
                    expObligations,
                    expPaid,
                    batchMismatches,
                    discrepancies
            );
        }
    }

    private long queryLong(Connection conn, String sql) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(sql); ResultSet rs = ps.executeQuery()) {
            return rs.next() ? rs.getLong(1) : 0L;
        }
    }

    private long queryLongWithTs(Connection conn, String sql, Timestamp from, Timestamp to) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setTimestamp(1, from);
            ps.setTimestamp(2, to);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getLong(1) : 0L;
            }
        }
    }
}
