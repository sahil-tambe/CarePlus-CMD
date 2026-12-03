package com.hms.util;

import com.hms.model.Invoice;
import com.hms.model.Patient;

import java.awt.Desktop;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

public final class WhatsAppShareUtil {
    private WhatsAppShareUtil() {
    }

    public static String buildReceiptMessage(Patient patient, Invoice invoice, String hospitalName) {
        return "Namaste " + patient.getFullName() + ",\n"
                + "Receipt from " + hospitalName + "\n"
                + "UHID: " + patient.getUhid() + "\n"
                + "Invoice: " + invoice.getInvoiceNo() + "\n"
                + "Total: Rs." + invoice.getTotalAmount() + "\n"
                + "Paid: Rs." + invoice.getPaidAmount() + "\n"
                + "Balance Due: Rs." + invoice.getBalanceDue() + "\n"
                + "Thank you for visiting!";
    }

    public static String buildWhatsAppUrl(String phone, String message) {
        String digits = phone.replaceAll("\\D", "");
        if (digits.length() == 10) {
            digits = "91" + digits;
        }
        String encoded = URLEncoder.encode(message, StandardCharsets.UTF_8);
        return "https://wa.me/" + digits + "?text=" + encoded;
    }

    public static void openInBrowser(String phone, String message) {
        try {
            if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) {
                Desktop.getDesktop().browse(URI.create(buildWhatsAppUrl(phone, message)));
            }
        } catch (Exception ignored) {
            // URL can still be printed or copied if headless
        }
    }
}
