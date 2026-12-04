package com.hms.util;

import com.hms.exception.HmsException;
import com.hms.model.Patient;
import com.opencsv.CSVWriter;

import java.io.FileWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;

public final class CsvExporter {
    private CsvExporter() {
    }

    private static String safe(String s) {
        if (s == null) return "";
        return s.stripLeading().matches("(?s)^[=+@-].*") || s.startsWith("\t") || s.startsWith("\r") ? "'" + s : s;
    }

    public static Path exportPatientsCsv(List<Patient> patients, String fileName) {
        try {
            Path dir = Paths.get("reports");
            Files.createDirectories(dir);
            Path out = dir.resolve(fileName);

            try (CSVWriter writer = new CSVWriter(new FileWriter(out.toFile()))) {
                writer.writeNext(new String[] {
                        "UHID", "Full_Name", "Phone", "Age", "Gender", "Blood_Group", "Referral_Source"
                });
                for (Patient p : patients) {
                    writer.writeNext(new String[] {
                            p.getUhid(),
                            safe(p.getFullName()),
                            safe(p.getPhone()),
                            String.valueOf(p.getAge()),
                            p.getGender().name(),
                            p.getBloodGroup() == null ? "" : p.getBloodGroup(),
                            safe(p.getReferralSource())
                    });
                }
            }
            return out;
        } catch (Exception e) {
            throw new HmsException("Failed to export patients CSV", e);
        }
    }

    public static Path exportManagementReportCsv(
            String title,
            List<String> headers,
            List<String[]> rows,
            String fileName
    ) {
        if (fileName == null || fileName.isBlank()
                || fileName.contains("..") || fileName.contains("/") || fileName.contains("\\")) {
            throw new HmsException("Invalid management CSV filename.");
        }
        String cleanName = fileName.endsWith(".csv") ? fileName : fileName + ".csv";
        try {
            Path dir = Paths.get("reports");
            Files.createDirectories(dir);
            try {
                Files.setPosixFilePermissions(dir, java.nio.file.attribute.PosixFilePermissions.fromString("rwx------"));
            } catch (UnsupportedOperationException ignored) {
            }
            Path out = dir.resolve(cleanName).normalize();
            if (!out.startsWith(dir.normalize())) {
                throw new HmsException("Invalid management CSV output path.");
            }
            try (CSVWriter writer = new CSVWriter(Files.newBufferedWriter(out, java.nio.charset.StandardCharsets.UTF_8))) {
                writer.writeNext(new String[]{safe(title)});
                if (headers != null && !headers.isEmpty()) {
                    writer.writeNext(headers.stream().map(CsvExporter::safe).toArray(String[]::new));
                }
                if (rows != null) {
                    for (String[] row : rows) {
                        if (row == null) continue;
                        String[] sanitized = new String[row.length];
                        for (int i = 0; i < row.length; i++) {
                            sanitized[i] = safe(row[i]);
                        }
                        writer.writeNext(sanitized);
                    }
                }
            }
            try {
                Files.setPosixFilePermissions(out, java.nio.file.attribute.PosixFilePermissions.fromString("rw-------"));
            } catch (UnsupportedOperationException ignored) {
            }
            return out;
        } catch (HmsException e) {
            throw e;
        } catch (Exception e) {
            throw new HmsException("Failed to export management report CSV", e);
        }
    }
}