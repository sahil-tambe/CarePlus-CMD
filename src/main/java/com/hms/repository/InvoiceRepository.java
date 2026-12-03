package com.hms.repository;

import com.hms.config.DatabaseConfig;
import com.hms.exception.*;
import com.hms.model.*;
import java.sql.*;
import java.util.*;

public class InvoiceRepository {
    public Invoice findByNumber(String number) {
        try (Connection c = DatabaseConfig.getConnection()) {
            Invoice i;
            try (PreparedStatement p = c.prepareStatement("SELECT * FROM invoices WHERE invoice_no=? AND branch_id=1")) {
                p.setString(1,number);
                try (ResultSet r=p.executeQuery()) { if (!r.next()) throw new ResourceNotFoundException("Invoice not found."); i=map(r); }
            }
            List<InvoiceItem> items = new ArrayList<>();
            try (PreparedStatement p = c.prepareStatement("SELECT * FROM invoice_items WHERE invoice_id=? ORDER BY item_id")) {
                p.setInt(1,i.getInvoiceId());
                try (ResultSet r=p.executeQuery()) { while(r.next()) { InvoiceItem item = new InvoiceItem(); item.setDescription(r.getString("description")); item.setItemType(r.getString("item_type")); item.setQuantity(r.getInt("quantity")); item.setUnitPrice(r.getBigDecimal("unit_price")); item.setLineTotal(r.getBigDecimal("line_total")); items.add(item); } }
            }
            i.setItems(items); return i;
        } catch (SQLException e) { throw new DatabaseException("Unable to load invoice.",e); }
    }
    public List<Invoice> outstanding(int patientId) {
        List<Invoice> list = new ArrayList<>();
        try (Connection c = DatabaseConfig.getConnection(); PreparedStatement p = c.prepareStatement("SELECT * FROM invoices WHERE branch_id=1 AND patient_id=? AND total_amount-waived_amount-paid_amount>0 ORDER BY created_at DESC")) {
            p.setInt(1,patientId);
            try (ResultSet r=p.executeQuery()) { while(r.next()) list.add(map(r)); }
            return list;
        } catch (SQLException e) { throw new DatabaseException("Unable to load outstanding invoices.",e); }
    }
    private Invoice map(ResultSet r) throws SQLException {
        Invoice i = new Invoice(); i.setInvoiceId(r.getInt("invoice_id")); i.setInvoiceNo(r.getString("invoice_no")); i.setBranchId(r.getInt("branch_id")); i.setPatientId(r.getInt("patient_id")); i.setSubtotal(r.getBigDecimal("subtotal")); i.setDiscount(r.getBigDecimal("discount")); i.setWaivedAmount(r.getBigDecimal("waived_amount")); i.setTotalAmount(r.getBigDecimal("total_amount")); i.setPaidAmount(r.getBigDecimal("paid_amount")); i.setStatus(InvoiceStatus.valueOf(r.getString("status"))); i.setCreatedAt(r.getTimestamp("created_at").toLocalDateTime()); return i;
    }
}
