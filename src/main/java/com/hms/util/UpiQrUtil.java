package com.hms.util;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.client.j2se.MatrixToImageWriter;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;
import com.hms.exception.HmsException;

import java.awt.image.BufferedImage;
import java.math.BigDecimal;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

public final class UpiQrUtil {
    private UpiQrUtil() {
    }

    public static String buildUpiUri(String upiId, String payeeName, BigDecimal amount, String note) {
        String safePayee = URLEncoder.encode(payeeName == null ? "Hospital" : payeeName, StandardCharsets.UTF_8);
        String safeNote = URLEncoder.encode(note == null ? "Hospital Bill" : note, StandardCharsets.UTF_8);
        String amt = amount == null ? "0.00" : amount.toPlainString();
        return "upi://pay?pa=" + upiId.trim()
                + "&pn=" + safePayee
                + "&am=" + amt
                + "&cu=INR"
                + "&tn=" + safeNote;
    }

    public static BufferedImage generateQrImage(String upiUri, int size) {
        try {
            QRCodeWriter writer = new QRCodeWriter();
            BitMatrix matrix = writer.encode(upiUri, BarcodeFormat.QR_CODE, size, size);
            return MatrixToImageWriter.toBufferedImage(matrix);
        } catch (Exception e) {
            throw new HmsException("Failed to generate UPI QR code: " + e.getMessage(), e);
        }
    }
}