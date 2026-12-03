package com.hms.util;

import com.hms.config.DatabaseConfig;
import com.hms.exception.HmsException;
import com.hms.model.Invoice;
import com.hms.model.InvoiceItem;
import com.hms.model.Patient;
import com.lowagie.text.*;
import com.lowagie.text.pdf.PdfPCell;
import com.lowagie.text.pdf.PdfPTable;
import com.lowagie.text.pdf.PdfWriter;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

public final class PdfReceiptGenerator {
    private PdfReceiptGenerator() {
    }

    public static Path generateReceiptPdf(Invoice invoice, Patient patient) {
        try {
            Path dir = Paths.get("receipts");
            Files.createDirectories(dir);

            String fileName = invoice.getInvoiceNo() + ".pdf";
            Path outputPath = dir.resolve(fileName);

            Document document = new Document(PageSize.A4, 36, 36, 36, 36);
            PdfWriter.getInstance(document, new FileOutputStream(outputPath.toFile()));
            document.open();

            String hospitalName = DatabaseConfig.getProperty("hospital.name");
            String branchName = DatabaseConfig.getProperty("hospital.branch");
            String address = DatabaseConfig.getProperty("hospital.address");
            String phone = DatabaseConfig.getProperty("hospital.phone");
            String regNo = DatabaseConfig.getProperty("hospital.regNo");
            String upiId = DatabaseConfig.getProperty("hospital.upiId");

            Font titleFont = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 16);
            Font subFont = FontFactory.getFont(FontFactory.HELVETICA, 10);
            Font boldFont = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 10);

            Paragraph header = new Paragraph(hospitalName + " (" + branchName + ")\n", titleFont);
            header.add(new Paragraph(address + " | Tel: " + phone + " | Reg: " + regNo + "\n", subFont));
            header.setSpacingAfter(10);
            document.add(header);

            Paragraph meta = new Paragraph();
            meta.add(new Chunk("Invoice No: ", boldFont));
            meta.add(new Chunk(invoice.getInvoiceNo() + "    |    ", subFont));
            meta.add(new Chunk("Status: ", boldFont));
            meta.add(new Chunk(invoice.getStatus().name() + "    |    ", subFont));
            meta.add(new Chunk("Date: ", boldFont));
            meta.add(new Chunk((invoice.getCreatedAt() == null ? LocalDateTime.now() : invoice.getCreatedAt()).format(DateTimeFormatter.ofPattern("dd-MMM-yyyy HH:mm")) + "\n",
                    subFont));

            meta.add(new Chunk("Patient: ", boldFont));
            meta.add(new Chunk(patient.getFullName() + " (" + patient.getUhid() + ") | Age/Sex: " + patient.getAge()
                    + "/" + patient.getGender() + "\n", subFont));
            meta.add(new Chunk("Phone: ", boldFont));
            meta.add(new Chunk(
                    patient.getPhone() + "\n",
                    subFont));
            meta.setSpacingAfter(12);
            document.add(meta);

            PdfPTable table = new PdfPTable(4);
            table.setWidthPercentage(100);
            table.setWidths(new float[] { 4.5f, 1.2f, 1.8f, 2.0f });

            addHeaderCell(table, "Description / Item", boldFont);
            addHeaderCell(table, "Qty", boldFont);
            addHeaderCell(table, "Rate (INR )", boldFont);
            addHeaderCell(table, "Amount (INR )", boldFont);

            for (InvoiceItem item : invoice.getItems()) {
                table.addCell(new Phrase(item.getDescription() + " [" + item.getItemType() + "]", subFont));
                table.addCell(new Phrase(String.valueOf(item.getQuantity()), subFont));
                table.addCell(new Phrase(item.getUnitPrice().toPlainString(), subFont));
                table.addCell(new Phrase(item.getLineTotal().toPlainString(), subFont));
            }
            document.add(table);

            Paragraph summary = new Paragraph("\n", subFont);
            summary.add(new Chunk("Subtotal: INR " + invoice.getSubtotal() + "\n", subFont));
            summary.add(
                    new Chunk("Discount: INR " + invoice.getDiscount() + " | Waived: INR " + invoice.getWaivedAmount() + "\n",
                            subFont));
            summary.add(new Chunk("Net Total: INR " + invoice.getTotalAmount() + "\n", boldFont));
            summary.add(new Chunk("Paid: INR " + invoice.getPaidAmount() + "\n", subFont));
            summary.add(new Chunk("Balance Due: INR " + invoice.getBalanceDue() + "\n", boldFont));
            document.add(summary);

            BigDecimal due = invoice.getBalanceDue();
            if (due.compareTo(BigDecimal.ZERO) > 0 && upiId != null && !upiId.isBlank()) {
                String upiUri = UpiQrUtil.buildUpiUri(upiId, hospitalName, due, invoice.getInvoiceNo());
                BufferedImage qrImage = UpiQrUtil.generateQrImage(upiUri, 150);
                ByteArrayOutputStream baos = new ByteArrayOutputStream();
                ImageIO.write(qrImage, "PNG", baos);
                Image pdfQr = Image.getInstance(baos.toByteArray());
                pdfQr.setAlignment(Image.ALIGN_LEFT);

                document.add(
                        new Paragraph("\nScan to Pay Balance Due (INR " + due + ") via UPI (" + upiId + "):", boldFont));
                document.add(pdfQr);
            }

            document.close();
            return outputPath;
        } catch (Exception e) {
            throw new HmsException("Failed to generate PDF receipt for " + invoice.getInvoiceNo(), e);
        }
    }

    private static void addHeaderCell(PdfPTable table, String text, Font font) {
        PdfPCell cell = new PdfPCell(new Phrase(text, font));
        cell.setPadding(6);
        table.addCell(cell);
    }
}