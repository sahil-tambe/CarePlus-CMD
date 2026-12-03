package com.hms.service;

import com.hms.exception.ValidationException;
import com.hms.model.InvoiceItem;
import com.hms.model.PaymentMode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class BillingServiceTest {

    private final BillingService billingService = new BillingService();

    @Test
    @DisplayName("Should reject empty invoice items list")
    void shouldRejectEmptyInvoiceItems() {
        assertThrows(ValidationException.class, () -> billingService.createInvoiceAndRecordPayment(
                1, 1, null, null,
                Collections.emptyList(),
                BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO,
                null, null, 1));
    }

    @Test
    @DisplayName("Should reject negative quantity or unit price")
    void shouldRejectNegativeQuantityOrUnitPrice() {
        InvoiceItem item1 = new InvoiceItem();
        item1.setItemType("CONSULTATION");
        item1.setDescription("OPD");
        item1.setQuantity(0);
        item1.setUnitPrice(new BigDecimal("500.00"));

        assertThrows(ValidationException.class, () -> billingService.createInvoiceAndRecordPayment(
                1, 1, null, null,
                List.of(item1),
                BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO,
                null, null, 1));

        InvoiceItem item2 = new InvoiceItem();
        item2.setItemType("CONSULTATION");
        item2.setDescription("OPD");
        item2.setQuantity(1);
        item2.setUnitPrice(new BigDecimal("-100.00"));

        assertThrows(ValidationException.class, () -> billingService.createInvoiceAndRecordPayment(
                1, 1, null, null,
                List.of(item2),
                BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO,
                null, null, 1));
    }

    @Test
    @DisplayName("Should reject negative discount, waiver, or payment")
    void shouldRejectNegativeFinancialModifiers() {
        InvoiceItem item = new InvoiceItem();
        item.setItemType("CONSULTATION");
        item.setDescription("OPD");
        item.setQuantity(1);
        item.setUnitPrice(new BigDecimal("500.00"));

        // Negative discount
        assertThrows(ValidationException.class, () -> billingService.createInvoiceAndRecordPayment(
                1, 1, null, null,
                List.of(item),
                new BigDecimal("-50.00"), BigDecimal.ZERO, BigDecimal.ZERO,
                null, null, 1));

        // Negative waiver
        assertThrows(ValidationException.class, () -> billingService.createInvoiceAndRecordPayment(
                1, 1, null, null,
                List.of(item),
                BigDecimal.ZERO, new BigDecimal("-20.00"), BigDecimal.ZERO,
                null, null, 1));

        // Negative payment
        assertThrows(ValidationException.class, () -> billingService.createInvoiceAndRecordPayment(
                1, 1, null, null,
                List.of(item),
                BigDecimal.ZERO, BigDecimal.ZERO, new BigDecimal("-100.00"),
                null, null, 1));
    }

    @Test
    @DisplayName("Should reject payment exceeding net billable amount")
    void shouldRejectPaymentExceedingNetTotal() {
        InvoiceItem item = new InvoiceItem();
        item.setItemType("CONSULTATION");
        item.setDescription("OPD Consultation");
        item.setQuantity(1);
        item.setUnitPrice(new BigDecimal("500.00"));

        assertThrows(ValidationException.class, () -> billingService.createInvoiceAndRecordPayment(
                1, 1, null, null,
                List.of(item),
                BigDecimal.ZERO, BigDecimal.ZERO, new BigDecimal("600.00"),
                PaymentMode.CASH, null, 1));
    }

    @Test
    @DisplayName("Should reject UPI payment without verified reference number (UTR)")
    void shouldRejectUpiWithoutReferenceNumber() {
        InvoiceItem item = new InvoiceItem();
        item.setItemType("CONSULTATION");
        item.setDescription("OPD Consultation");
        item.setQuantity(1);
        item.setUnitPrice(new BigDecimal("500.00"));

        // Null reference
        assertThrows(ValidationException.class, () -> billingService.createInvoiceAndRecordPayment(
                1, 1, null, null,
                List.of(item),
                BigDecimal.ZERO, BigDecimal.ZERO, new BigDecimal("500.00"),
                PaymentMode.UPI, null, 1));

        // Blank reference
        assertThrows(ValidationException.class, () -> billingService.createInvoiceAndRecordPayment(
                1, 1, null, null,
                List.of(item),
                BigDecimal.ZERO, BigDecimal.ZERO, new BigDecimal("500.00"),
                PaymentMode.UPI, "   ", 1));

        // Unverified placeholder reference
        assertThrows(ValidationException.class, () -> billingService.createInvoiceAndRecordPayment(
                1, 1, null, null,
                List.of(item),
                BigDecimal.ZERO, BigDecimal.ZERO, new BigDecimal("500.00"),
                PaymentMode.UPI, "PENDING", 1));
    }
}
