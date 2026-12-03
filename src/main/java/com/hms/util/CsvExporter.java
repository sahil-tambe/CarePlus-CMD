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
}