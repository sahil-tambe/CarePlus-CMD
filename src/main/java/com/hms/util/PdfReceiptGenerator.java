package com.hms.util;

import com.hms.config.DatabaseConfig;
import com.hms.exception.HmsException;
import com.hms.model.BedOccupancyRecord;
import com.hms.model.CreditNote;
import com.hms.model.Invoice;
import com.hms.model.InvoiceItem;
import com.hms.model.InvoiceStatus;
import com.hms.model.IpdAdmission;
import com.hms.model.LabOrder;
import com.hms.model.LabResult;
import com.hms.model.MedicalDischargeSummary;
import com.hms.model.Patient;
import com.hms.model.PaymentRecord;
import com.hms.model.Prescription;
import com.hms.model.PrescriptionItem;
import com.hms.model.RefundRecord;
import com.lowagie.text.*;
import com.lowagie.text.pdf.PdfPCell;
import com.lowagie.text.pdf.PdfPTable;
import com.lowagie.text.pdf.PdfWriter;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

public final class PdfReceiptGenerator {
    private PdfReceiptGenerator() {
    }

    public static Path generateReceiptPdf(Invoice invoice, Patient patient) {
        return generateInvoicePdf(invoice, patient, null);
    }

    public static Path generateInvoicePdf(Invoice invoice, Patient patient, String billedBy) {
        try {
            Path dir = Paths.get("receipts");
            Files.createDirectories(dir);
            setRestrictivePermissions(dir, "rwx------");

            Path outputPath = dir.resolve(invoice.getInvoiceNo() + ".pdf");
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
            if (invoice.getStatus() == InvoiceStatus.CANCELLED) {
                header.add(new Paragraph("TAX / HOSPITAL INVOICE [CANCELLED]\n", boldFont));
                if (invoice.getCancellationReason() != null && !invoice.getCancellationReason().isBlank()) {
                    header.add(new Paragraph("Cancellation Reason: " + invoice.getCancellationReason() + "\n", subFont));
                }
            } else {
                header.add(new Paragraph("TAX / HOSPITAL INVOICE\n", boldFont));
            }
            header.setSpacingAfter(10);
            document.add(header);

            Paragraph meta = new Paragraph();
            meta.add(new Chunk("Invoice No: ", boldFont));
            meta.add(new Chunk(invoice.getInvoiceNo() + "    |    ", subFont));
            meta.add(new Chunk("Status: ", boldFont));
            meta.add(new Chunk(invoice.getStatus().name() + "    |    ", subFont));
            meta.add(new Chunk("Date: ", boldFont));
            meta.add(new Chunk((invoice.getCreatedAt() == null ? LocalDateTime.now() : invoice.getCreatedAt())
                    .format(DateTimeFormatter.ofPattern("dd-MMM-yyyy HH:mm")) + "\n", subFont));

            meta.add(new Chunk("Patient: ", boldFont));
            meta.add(new Chunk(patient.getFullName() + " (" + patient.getUhid() + ")\n", subFont));
            if (billedBy != null && !billedBy.isBlank()) {
                meta.add(new Chunk("Prepared By: ", boldFont));
                meta.add(new Chunk(billedBy + "\n", subFont));
            }
            meta.setSpacingAfter(12);
            document.add(meta);

            PdfPTable table = new PdfPTable(4);
            table.setWidthPercentage(100);
            table.setWidths(new float[] { 4.5f, 1.2f, 1.8f, 2.0f });

            addHeaderCell(table, "Description / Item", boldFont);
            addHeaderCell(table, "Qty", boldFont);
            addHeaderCell(table, "Rate (INR)", boldFont);
            addHeaderCell(table, "Amount (INR)", boldFont);

            for (InvoiceItem item : invoice.getItems()) {
                table.addCell(new Phrase(item.getDescription() + " [" + item.getItemType() + "]", subFont));
                table.addCell(new Phrase(String.valueOf(item.getQuantity()), subFont));
                table.addCell(new Phrase(item.getUnitPrice().toPlainString(), subFont));
                table.addCell(new Phrase(item.getLineTotal().toPlainString(), subFont));
            }
            document.add(table);

            Paragraph summary = new Paragraph("\n", subFont);
            summary.add(new Chunk("Subtotal: INR " + invoice.getSubtotal() + "\n", subFont));
            summary.add(new Chunk("Discount: INR " + invoice.getDiscount()
                    + " | Tax: INR " + invoice.getTaxAmount()
                    + " | Waived: INR " + invoice.getWaivedAmount()
                    + " | Credit Notes: INR " + invoice.getCreditNoteAmount() + "\n", subFont));
            summary.add(new Chunk("Net Total: INR " + invoice.getTotalAmount() + "\n", boldFont));
            summary.add(new Chunk("Paid: INR " + invoice.getPaidAmount() + "\n", subFont));
            summary.add(new Chunk("Balance Due: INR " + invoice.getBalanceDue() + "\n", boldFont));
            document.add(summary);

            BigDecimal due = invoice.getBalanceDue();
            if (invoice.getStatus() != InvoiceStatus.CANCELLED
                    && invoice.getStatus() != InvoiceStatus.DRAFT
                    && due.compareTo(BigDecimal.ZERO) > 0
                    && upiId != null && !upiId.isBlank()) {
                String upiUri = UpiQrUtil.buildUpiUri(upiId, hospitalName, due, invoice.getInvoiceNo());
                BufferedImage qrImage = UpiQrUtil.generateQrImage(upiUri, 150);
                ByteArrayOutputStream baos = new ByteArrayOutputStream();
                ImageIO.write(qrImage, "PNG", baos);
                Image pdfQr = Image.getInstance(baos.toByteArray());
                pdfQr.setAlignment(Image.ALIGN_LEFT);

                document.add(new Paragraph("\nScan to Pay Balance Due (INR " + due + ") via UPI (" + upiId + "):", boldFont));
                document.add(pdfQr);
            }

            document.close();
            setRestrictivePermissions(outputPath, "rw-------");
            return outputPath;
        } catch (Exception e) {
            throw new HmsException("Failed to generate PDF invoice for " + invoice.getInvoiceNo(), e);
        }
    }

    public static Path generatePaymentReceiptPdf(PaymentRecord payment, Invoice invoice, Patient patient) {
        try {
            Path dir = Paths.get("receipts");
            Files.createDirectories(dir);
            setRestrictivePermissions(dir, "rwx------");

            String safeName = (payment.getReceiptNo() != null ? payment.getReceiptNo() : "RCPT-" + payment.getPaymentId()) + ".pdf";
            Path outputPath = dir.resolve(safeName);
            Document document = new Document(PageSize.A4, 36, 36, 36, 36);
            PdfWriter.getInstance(document, new FileOutputStream(outputPath.toFile()));
            document.open();

            String hospitalName = DatabaseConfig.getProperty("hospital.name");
            String branchName = DatabaseConfig.getProperty("hospital.branch");

            Font titleFont = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 16);
            Font boldFont = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 10);
            Font subFont = FontFactory.getFont(FontFactory.HELVETICA, 10);

            document.add(new Paragraph(hospitalName + " (" + branchName + ") - PAYMENT RECEIPT\n\n", titleFont));
            document.add(new Paragraph("Receipt No   : " + safeName.replace(".pdf", ""), boldFont));
            document.add(new Paragraph("Invoice No   : " + invoice.getInvoiceNo(), subFont));
            document.add(new Paragraph("Patient      : " + patient.getFullName() + " (" + patient.getUhid() + ")", subFont));
            document.add(new Paragraph("Payment Date : " + (payment.getCreatedAt() == null ? LocalDateTime.now() : payment.getCreatedAt())
                    .format(DateTimeFormatter.ofPattern("dd-MMM-yyyy HH:mm")), subFont));
            document.add(new Paragraph("Amount Paid  : INR " + payment.getAmount(), boldFont));
            document.add(new Paragraph("Payment Mode : " + payment.getPaymentMode(), subFont));
            if (payment.getReferenceNo() != null) {
                document.add(new Paragraph("Reference No : " + payment.getReferenceNo(), subFont));
            }
            document.add(new Paragraph("Remaining Due: INR " + invoice.getBalanceDue(), boldFont));

            document.close();
            setRestrictivePermissions(outputPath, "rw-------");
            return outputPath;
        } catch (Exception e) {
            throw new HmsException("Failed to generate payment receipt PDF.", e);
        }
    }

    public static Path generateRefundReceiptPdf(RefundRecord refund, Invoice invoice, Patient patient) {
        try {
            Path dir = Paths.get("receipts");
            Files.createDirectories(dir);
            setRestrictivePermissions(dir, "rwx------");

            String refundNo = refund.getRefundNo() != null ? refund.getRefundNo() : "RFND-" + refund.getRefundId();
            Path outputPath = dir.resolve(refundNo + ".pdf");
            Document document = new Document(PageSize.A4, 36, 36, 36, 36);
            PdfWriter.getInstance(document, new FileOutputStream(outputPath.toFile()));
            document.open();

            String hospitalName = DatabaseConfig.getProperty("hospital.name");
            String branchName = DatabaseConfig.getProperty("hospital.branch");

            Font titleFont = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 16);
            Font boldFont = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 10);
            Font subFont = FontFactory.getFont(FontFactory.HELVETICA, 10);

            document.add(new Paragraph(hospitalName + " (" + branchName + ") - REFUND RECEIPT\n\n", titleFont));
            document.add(new Paragraph("Refund No      : " + refundNo, boldFont));
            document.add(new Paragraph("Invoice No     : " + (invoice != null ? invoice.getInvoiceNo() : refund.getInvoiceId()), subFont));
            if (patient != null) {
                document.add(new Paragraph("Patient        : " + patient.getFullName() + " (" + patient.getUhid() + ")", subFont));
            }
            document.add(new Paragraph("Original Pay ID: " + refund.getPaymentId(), subFont));
            document.add(new Paragraph("Refund Date    : " + (refund.getCreatedAt() == null ? LocalDateTime.now() : refund.getCreatedAt().toLocalDateTime())
                    .format(DateTimeFormatter.ofPattern("dd-MMM-yyyy HH:mm")), subFont));
            document.add(new Paragraph("Refund Amount  : INR " + refund.getRefundAmount(), boldFont));
            document.add(new Paragraph("Refund Mode    : " + refund.getRefundMode(), subFont));
            document.add(new Paragraph("Status         : " + refund.getVerificationStatus(), subFont));
            if (refund.getExternalReference() != null && !refund.getExternalReference().isBlank()) {
                document.add(new Paragraph("Reference No   : " + refund.getExternalReference(), subFont));
            }
            if (refund.getReason() != null && !refund.getReason().isBlank()) {
                document.add(new Paragraph("Reason         : " + refund.getReason(), subFont));
            }

            document.close();
            setRestrictivePermissions(outputPath, "rw-------");
            return outputPath;
        } catch (Exception e) {
            throw new HmsException("Failed to generate refund receipt PDF.", e);
        }
    }

    public static Path generateCreditNotePdf(CreditNote creditNote, Invoice invoice, Patient patient) {
        try {
            Path dir = Paths.get("receipts");
            Files.createDirectories(dir);
            setRestrictivePermissions(dir, "rwx------");

            String cnNo = creditNote.getCreditNoteNo() != null ? creditNote.getCreditNoteNo() : "CN-" + creditNote.getCreditNoteId();
            Path outputPath = dir.resolve(cnNo + ".pdf");
            Document document = new Document(PageSize.A4, 36, 36, 36, 36);
            PdfWriter.getInstance(document, new FileOutputStream(outputPath.toFile()));
            document.open();

            String hospitalName = DatabaseConfig.getProperty("hospital.name");
            String branchName = DatabaseConfig.getProperty("hospital.branch");

            Font titleFont = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 16);
            Font boldFont = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 10);
            Font subFont = FontFactory.getFont(FontFactory.HELVETICA, 10);

            document.add(new Paragraph(hospitalName + " (" + branchName + ") - CREDIT NOTE\n\n", titleFont));
            document.add(new Paragraph("Credit Note No : " + cnNo, boldFont));
            document.add(new Paragraph("Invoice No     : " + (invoice != null ? invoice.getInvoiceNo() : creditNote.getInvoiceId()), subFont));
            if (patient != null) {
                document.add(new Paragraph("Patient        : " + patient.getFullName() + " (" + patient.getUhid() + ")", subFont));
            }
            document.add(new Paragraph("Issued Date    : " + (creditNote.getCreatedAt() == null ? LocalDateTime.now() : creditNote.getCreatedAt().toLocalDateTime())
                    .format(DateTimeFormatter.ofPattern("dd-MMM-yyyy HH:mm")), subFont));
            document.add(new Paragraph("Credit Amount  : INR " + creditNote.getAmount(), boldFont));
            document.add(new Paragraph("Status         : " + creditNote.getStatus(), subFont));
            if (creditNote.getReason() != null && !creditNote.getReason().isBlank()) {
                document.add(new Paragraph("Reason         : " + creditNote.getReason(), subFont));
            }
            if (invoice != null) {
                document.add(new Paragraph("Updated Inv Due: INR " + invoice.getBalanceDue(), boldFont));
            }

            document.close();
            setRestrictivePermissions(outputPath, "rw-------");
            return outputPath;
        } catch (Exception e) {
            throw new HmsException("Failed to generate credit note PDF.", e);
        }
    }

    public static Path generateDischargeDocumentPdf(
            IpdAdmission adm,
            Patient patient,
            String doctorName,
            java.util.List<BedOccupancyRecord> history,
            String docNo,
            String preparedBy) {
        try {
            Path dir = Paths.get("receipts");
            Files.createDirectories(dir);
            setRestrictivePermissions(dir, "rwx------");

            Path outputPath = dir.resolve(docNo + ".pdf");
            Document document = new Document(PageSize.A4, 36, 36, 36, 36);
            PdfWriter.getInstance(document, new FileOutputStream(outputPath.toFile()));
            document.open();

            String hospitalName = DatabaseConfig.getProperty("hospital.name");
            String branchName = DatabaseConfig.getProperty("hospital.branch");

            Font titleFont = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 16);
            Font boldFont = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 10);
            Font subFont = FontFactory.getFont(FontFactory.HELVETICA, 10);

            document.add(new Paragraph(hospitalName + " (" + branchName + ")\n", titleFont));
            document.add(new Paragraph("ADMINISTRATIVE IPD DISCHARGE DOCUMENT\n", boldFont));
            document.add(new Paragraph("(Administrative record only; not a clinical medical discharge summary.)\n\n", subFont));

            document.add(new Paragraph("Document No     : " + docNo, boldFont));
            document.add(new Paragraph("Admission No    : " + (adm.getAdmissionNo() != null ? adm.getAdmissionNo() : "ADM-" + adm.getAdmissionId()), subFont));
            document.add(new Paragraph("Patient         : " + patient.getFullName() + " (" + patient.getUhid() + ")", subFont));
            document.add(new Paragraph("Treating Doctor : " + (doctorName != null ? doctorName : "Doctor #" + adm.getDoctorId()), subFont));
            document.add(new Paragraph("Admitted At     : " + adm.getAdmittedAt(), subFont));
            document.add(new Paragraph("Discharged At   : " + (adm.getDischargedAt() != null ? adm.getDischargedAt() : "Pending"), subFont));
            document.add(new Paragraph("Discharge Status: " + adm.getStatus(), boldFont));
            document.add(new Paragraph("Final Invoice ID: " + (adm.getFinalInvoiceId() != null ? adm.getFinalInvoiceId() : "N/A"), subFont));
            document.add(new Paragraph("Prepared By     : " + (preparedBy != null ? preparedBy : "System"), subFont));

            if (history != null && !history.isEmpty()) {
                document.add(new Paragraph("\nBed / Ward Stay History:", boldFont));
                for (BedOccupancyRecord rec : history) {
                    document.add(new Paragraph("  Bed #" + rec.getBedId() + " | Rate INR " + rec.getDailyRateSnapshot()
                            + " | From " + rec.getStartedAt() + " To " + (rec.getEndedAt() != null ? rec.getEndedAt() : "Present"), subFont));
                }
            }

            document.close();
            setRestrictivePermissions(outputPath, "rw-------");
            return outputPath;
        } catch (Exception e) {
            throw new HmsException("Failed to generate administrative discharge document PDF.", e);
        }
    }

    private static void setRestrictivePermissions(Path path, String posixMode) {
        try {
            if (Files.getFileStore(path).supportsFileAttributeView("posix")) {
                Files.setPosixFilePermissions(path, PosixFilePermissions.fromString(posixMode));
            }
        } catch (IOException | UnsupportedOperationException ignored) {
            // Best-effort on non-POSIX filesystems
        }
    }

    private static void addHeaderCell(PdfPTable table, String text, Font font) {
        PdfPCell cell = new PdfPCell(new Phrase(text, font));
        cell.setPadding(5);
        table.addCell(cell);
    }

    public static Path generatePrescriptionPdf(Prescription rx, Patient patient, String doctorName, String regNo) {
        try {
            Path dir = Paths.get("receipts");
            Files.createDirectories(dir);
            setRestrictivePermissions(dir, "rwx------");
            Path outputPath = dir.resolve(rx.getPrescriptionNo() + ".pdf");

            Document document = new Document(PageSize.A4, 36, 36, 36, 36);
            PdfWriter.getInstance(document, new FileOutputStream(outputPath.toFile()));
            document.open();

            String hospitalName = DatabaseConfig.getProperty("hospital.name");
            String branchName = DatabaseConfig.getProperty("hospital.branch");
            Font titleFont = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 16);
            Font boldFont = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 10);
            Font subFont = FontFactory.getFont(FontFactory.HELVETICA, 10);

            document.add(new Paragraph(hospitalName + " (" + branchName + ") - CLINICAL PRESCRIPTION\n", titleFont));
            if ("DRAFT".equals(rx.getStatus()) || "CANCELLED".equals(rx.getStatus()) || "AMENDED".equals(rx.getStatus())) {
                document.add(new Paragraph("[STATUS: " + rx.getStatus() + "]\n", boldFont));
            }
            document.add(new Paragraph("Prescription No : " + rx.getPrescriptionNo() + " (v" + rx.getVersionNo() + ")", boldFont));
            document.add(new Paragraph("Patient         : " + patient.getFullName() + " (" + patient.getUhid() + ")", subFont));
            document.add(new Paragraph("Prescribing Doc : " + (doctorName != null ? doctorName : "Doctor #" + rx.getPrescribingDoctorId())
                    + (regNo != null && !regNo.isBlank() ? " | Reg: " + regNo : ""), subFont));
            document.add(new Paragraph("Status          : " + rx.getStatus() + "\n\n", subFont));

            for (PrescriptionItem it : rx.getItems()) {
                document.add(new Paragraph("- " + it.getMedicineNameSnapshot()
                        + (it.getStrength() != null ? " (" + it.getStrength() + ")" : "")
                        + " | Qty: " + it.getPrescribedQty()
                        + " | Dosage: " + it.getDosageInstructions()
                        + (it.getFrequency() != null ? " | Freq: " + it.getFrequency() : "")
                        + (it.getDurationText() != null ? " | Duration: " + it.getDurationText() : ""), subFont));
            }
            if (rx.getClinicianInstructions() != null && !rx.getClinicianInstructions().isBlank()) {
                document.add(new Paragraph("\nInstructions: " + rx.getClinicianInstructions(), subFont));
            }
            if (rx.getFollowUpInstructions() != null && !rx.getFollowUpInstructions().isBlank()) {
                document.add(new Paragraph("Follow-up   : " + rx.getFollowUpInstructions(), subFont));
            }

            document.close();
            setRestrictivePermissions(outputPath, "rw-------");
            return outputPath;
        } catch (Exception e) {
            throw new HmsException("Failed to generate prescription PDF.", e);
        }
    }

    public static Path generateLabReportPdf(LabOrder order, Patient patient, java.util.List<LabResult> results) {
        try {
            Path dir = Paths.get("receipts");
            Files.createDirectories(dir);
            setRestrictivePermissions(dir, "rwx------");
            Path outputPath = dir.resolve(order.getOrderNo() + ".pdf");

            Document document = new Document(PageSize.A4, 36, 36, 36, 36);
            PdfWriter.getInstance(document, new FileOutputStream(outputPath.toFile()));
            document.open();

            String hospitalName = DatabaseConfig.getProperty("hospital.name");
            String branchName = DatabaseConfig.getProperty("hospital.branch");
            Font titleFont = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 16);
            Font boldFont = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 10);
            Font subFont = FontFactory.getFont(FontFactory.HELVETICA, 10);

            document.add(new Paragraph(hospitalName + " (" + branchName + ") - LABORATORY REPORT\n", titleFont));
            boolean allVerifiedOrReleased = !"ORDERED".equals(order.getStatus())
                    && results.stream().noneMatch(r -> "DRAFT".equals(r.getStatus()));
            if (!allVerifiedOrReleased || !"RELEASED".equals(order.getStatus())) {
                document.add(new Paragraph("[DRAFT / UNVERIFIED REPORT - NOT FOR FINAL CLINICAL RELEASE]\n", boldFont));
            }
            document.add(new Paragraph("Order No   : " + order.getOrderNo() + " | Priority: " + order.getPriority(), boldFont));
            document.add(new Paragraph("Patient    : " + patient.getFullName() + " (" + patient.getUhid() + ")", subFont));
            document.add(new Paragraph("Status     : " + order.getStatus() + "\n\n", subFont));

            for (LabResult r : results) {
                document.add(new Paragraph("Test #" + r.getTestId() + " (v" + r.getVersionNo() + "): " + r.getResultValue()
                        + (r.getUnit() != null ? " " + r.getUnit() : "")
                        + (r.getApplicableReferenceRange() != null ? " [Ref: " + r.getApplicableReferenceRange() + "]" : "")
                        + " | Status: " + r.getStatus(), subFont));
                if (r.getLabComments() != null && !r.getLabComments().isBlank()) {
                    document.add(new Paragraph("  Comment: " + r.getLabComments(), subFont));
                }
            }

            document.close();
            setRestrictivePermissions(outputPath, "rw-------");
            return outputPath;
        } catch (Exception e) {
            throw new HmsException("Failed to generate lab report PDF.", e);
        }
    }

    public static Path generateMedicalDischargeSummaryPdf(MedicalDischargeSummary sum, Patient patient, String doctorName) {
        try {
            Path dir = Paths.get("receipts");
            Files.createDirectories(dir);
            setRestrictivePermissions(dir, "rwx------");
            Path outputPath = dir.resolve(sum.getSummaryNo() + ".pdf");

            Document document = new Document(PageSize.A4, 36, 36, 36, 36);
            PdfWriter.getInstance(document, new FileOutputStream(outputPath.toFile()));
            document.open();

            String hospitalName = DatabaseConfig.getProperty("hospital.name");
            String branchName = DatabaseConfig.getProperty("hospital.branch");
            Font titleFont = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 16);
            Font boldFont = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 10);
            Font subFont = FontFactory.getFont(FontFactory.HELVETICA, 10);

            document.add(new Paragraph(hospitalName + " (" + branchName + ") - MEDICAL DISCHARGE SUMMARY\n", titleFont));
            if (!"FINALIZED".equals(sum.getStatus())) {
                document.add(new Paragraph("[STATUS: " + sum.getStatus() + "]\n", boldFont));
            }
            document.add(new Paragraph("Summary No     : " + sum.getSummaryNo() + " (v" + sum.getVersionNo() + ")", boldFont));
            document.add(new Paragraph("Admission ID   : " + sum.getAdmissionId(), subFont));
            document.add(new Paragraph("Patient        : " + patient.getFullName() + " (" + patient.getUhid() + ")", subFont));
            document.add(new Paragraph("Treating Doc   : " + (doctorName != null ? doctorName : "Doctor #" + sum.getTreatingDoctorId()), subFont));
            document.add(new Paragraph("Diagnoses      : " + sum.getRecordedDiagnoses(), subFont));
            document.add(new Paragraph("Treatment      : " + sum.getTreatmentSummary(), subFont));
            document.add(new Paragraph("Condition      : " + sum.getConditionAtDischarge(), subFont));
            if (sum.getFollowUpInstructions() != null) {
                document.add(new Paragraph("Follow-up      : " + sum.getFollowUpInstructions(), subFont));
            }
            if (sum.getWarningSigns() != null) {
                document.add(new Paragraph("Warning Signs  : " + sum.getWarningSigns(), subFont));
            }

            document.close();
            setRestrictivePermissions(outputPath, "rw-------");
            return outputPath;
        } catch (Exception e) {
            throw new HmsException("Failed to generate medical discharge summary PDF.", e);
        }
    }

    public static Path generateManagementReportPdf(
            String title,
            String period,
            String generatedBy,
            java.util.List<String> lines,
            String fileName
    ) {
        if (fileName == null || fileName.isBlank()
                || fileName.contains("..") || fileName.contains("/") || fileName.contains("\\")) {
            throw new HmsException("Invalid management report filename.");
        }
        String cleanName = fileName.endsWith(".pdf") ? fileName : fileName + ".pdf";
        try {
            Path dir = Paths.get("reports");
            Files.createDirectories(dir);
            setRestrictivePermissions(dir, "rwx------");
            Path outputPath = dir.resolve(cleanName).normalize();
            if (!outputPath.startsWith(dir.normalize())) {
                throw new HmsException("Invalid management report output path.");
            }

            Document document = new Document(PageSize.A4, 36, 36, 36, 36);
            PdfWriter.getInstance(document, new FileOutputStream(outputPath.toFile()));
            document.open();

            String hospitalName = DatabaseConfig.getProperty("hospital.name");
            String branchName = DatabaseConfig.getProperty("hospital.branch");
            Font titleFont = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 15);
            Font boldFont = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 10);
            Font subFont = FontFactory.getFont(FontFactory.HELVETICA, 9);

            document.add(new Paragraph(hospitalName + " (" + branchName + ") - " + title + "\n", titleFont));
            document.add(new Paragraph("Period       : " + period, boldFont));
            document.add(new Paragraph("Generated By : " + (generatedBy == null ? "System" : generatedBy), subFont));
            document.add(new Paragraph("Generated At : " + LocalDateTime.now().format(DateTimeFormatter.ofPattern("dd-MMM-yyyy HH:mm")) + "\n", subFont));
            document.add(new Paragraph("------------------------------------------------------------------------", subFont));

            if (lines != null) {
                for (String line : lines) {
                    document.add(new Paragraph(line == null ? "" : line, subFont));
                }
            }

            document.close();
            setRestrictivePermissions(outputPath, "rw-------");
            return outputPath;
        } catch (HmsException e) {
            throw e;
        } catch (Exception e) {
            throw new HmsException("Failed to generate management report PDF.", e);
        }
    }
}
