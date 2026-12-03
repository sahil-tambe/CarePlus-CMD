package com.hms.service;

import com.hms.exception.ValidationException;
import com.hms.model.*;
import java.math.BigDecimal;
import java.util.List;
import java.util.Set;

/** Pure business rules, independent of PostgreSQL. */
public final class BillingRules {
    private BillingRules() {}
    public static BigDecimal money(BigDecimal n) {
        if (n == null || n.signum() < 0 || n.stripTrailingZeros().scale() > 2 || n.compareTo(new BigDecimal("99999999.99")) > 0)
            throw new ValidationException("Invalid INR amount (nonnegative, up to 2 decimal places). ");
        return n.setScale(2);
    }
    public static void payment(BigDecimal amount, PaymentMode mode, String ref) {
        money(amount);
        if (amount.signum() == 0) return;
        if (mode == null) throw new ValidationException("Payment mode required.");
        if (ref != null && ref.trim().length() > 100) throw new ValidationException("Reference too long.");
        if (mode == PaymentMode.UPI && (ref == null || ref.isBlank() || Set.of("PENDING", "UNVERIFIED").contains(ref.trim().toUpperCase(java.util.Locale.ROOT))))
            throw new ValidationException("Enter a bank-confirmed UPI reference; QR generation does not verify payment.");
    }
    public static BigDecimal validate(List<InvoiceItem> items, BigDecimal discount, BigDecimal waived, BigDecimal paid, PaymentMode mode, String ref) {
        if (items == null || items.isEmpty()) throw new ValidationException("Invoice must have items.");
        BigDecimal subtotal = BigDecimal.ZERO;
        for (InvoiceItem item : items) {
            if (item == null || item.getItemType() == null || !Set.of("CONSULTATION", "PHARMACY", "LAB", "PROCEDURE", "BED_CHARGE").contains(item.getItemType()) || item.getQuantity() <= 0 || item.getDescription() == null || item.getDescription().isBlank() || item.getDescription().length() > 255)
                throw new ValidationException("Invalid invoice item.");
            if ("PHARMACY".equals(item.getItemType()) != (item.getMedicineId() != null) || (item.getMedicineId() != null && item.getMedicineId() <= 0)) throw new ValidationException("Pharmacy item requires a valid medicine ID; other items must not have one.");
            BigDecimal line = money(money(item.getUnitPrice()).multiply(BigDecimal.valueOf(item.getQuantity())));
            item.setLineTotal(line);
            subtotal = money(subtotal.add(line));
        }
        BigDecimal due = subtotal.subtract(money(discount)).subtract(money(waived));
        if (due.signum() < 0) throw new ValidationException("Discount and waiver exceed subtotal.");
        payment(paid, mode, ref);
        if (paid.compareTo(due) > 0) throw new ValidationException("Payment exceeds billable balance.");
        return subtotal;
    }
}
