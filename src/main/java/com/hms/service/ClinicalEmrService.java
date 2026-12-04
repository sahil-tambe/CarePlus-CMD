package com.hms.service;

import com.hms.exception.ResourceNotFoundException;
import com.hms.exception.ValidationException;
import com.hms.model.*;
import com.hms.repository.AuditRepository;
import com.hms.repository.ClinicalEmrRepository;
import com.hms.security.Permission;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.MessageDigest;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

public class ClinicalEmrService {

    private static final long MAX_DOC_BYTES = 5L * 1024L * 1024L;
    private static final Set<String> ALLOWED_EXTENSIONS = Set.of(".pdf", ".txt", ".png", ".jpg", ".jpeg");
    private static final Map<String, Set<String>> VALID_VITAL_UNITS = Map.of(
            "BP", Set.of("mmHg"),
            "PULSE", Set.of("bpm"),
            "RESP_RATE", Set.of("breaths/min"),
            "TEMP", Set.of("C", "F"),
            "SPO2", Set.of("%"),
            "HEIGHT", Set.of("cm"),
            "WEIGHT", Set.of("kg")
    );

    private final ClinicalEmrRepository repository;
    private final AuthService authService;
    private final AuditRepository auditRepository;

    public ClinicalEmrService(
            ClinicalEmrRepository repository,
            AuthService authService,
            AuditRepository auditRepository) {
        this.repository = repository;
        this.authService = authService;
        this.auditRepository = auditRepository;
    }

    public ClinicalEncounter openEncounter(ClinicalEncounter enc) {
        User actor = requirePermissionIfConfigured(Permission.MANAGE_ENCOUNTERS);
        if (enc == null || enc.getPatientId() <= 0 || enc.getDoctorId() <= 0) {
            throw new ValidationException("Valid patient and doctor IDs are required.");
        }
        if (enc.getEncounterType() == null || enc.getEncounterType().isBlank()) {
            throw new ValidationException("Encounter type is required.");
        }
        enc.setBranchId(actor == null ? 1 : actor.getBranchId());
        return repository.openEncounter(enc, actor, auditRepository);
    }

    public ClinicalNote createNoteDraft(ClinicalNote note) {
        User actor = requirePermissionIfConfigured(Permission.CREATE_CLINICAL_NOTES);
        if (note == null || note.getEncounterId() <= 0 || note.getPatientId() <= 0) {
            throw new ValidationException("Valid encounter and patient IDs are required.");
        }
        note.setBranchId(actor == null ? 1 : actor.getBranchId());
        return repository.createNoteDraft(note, actor, auditRepository);
    }

    public ClinicalNote finalizeNote(int noteId) {
        User actor = requirePermissionIfConfigured(Permission.FINALIZE_CLINICAL_NOTES);
        return repository.finalizeNote(actor == null ? 1 : actor.getBranchId(), noteId, actor, auditRepository);
    }

    public ClinicalNote amendSignedNote(int parentNoteId, ClinicalNote updated, String reason) {
        User actor = requirePermissionIfConfigured(Permission.AMEND_CLINICAL_NOTES);
        if (reason == null || reason.trim().length() < 3) {
            throw new ValidationException("Mandatory amendment reason (3+ chars) is required.");
        }
        return repository.amendSignedNote(
                actor == null ? 1 : actor.getBranchId(), parentNoteId, updated, reason.trim(), actor, auditRepository);
    }

    public List<ClinicalNote> getNotesForPatient(int patientId) {
        User actor = requirePermissionIfConfigured(Permission.VIEW_CLINICAL_RECORDS);
        int branchId = actor == null ? 1 : actor.getBranchId();
        if (auditRepository != null && actor != null) {
            auditRepository.insert(branchId, actor.getUserId(), actor.getUsername(),
                    AuditAction.CLINICAL_RECORD_VIEWED.name(), "PATIENT_NOTES", String.valueOf(patientId),
                    AuditOutcome.SUCCESS, "viewed notes");
        }
        return repository.findNotesByPatient(branchId, patientId);
    }

    public PatientAllergy recordAllergy(PatientAllergy allergy) {
        User actor = requirePermissionIfConfigured(Permission.RECORD_ALLERGIES);
        if (allergy == null || allergy.getPatientId() <= 0) throw new ValidationException("Valid patient ID is required.");
        if ("KNOWN_ALLERGY".equals(allergy.getRecordStatus())
                && (allergy.getAllergen() == null || allergy.getAllergen().isBlank())) {
            throw new ValidationException("Allergen name is required when recording a known allergy.");
        }
        allergy.setBranchId(actor == null ? 1 : actor.getBranchId());
        return repository.recordAllergy(allergy, actor, auditRepository);
    }

    public List<PatientAllergy> getAllergiesForPatient(int patientId) {
        User actor = requirePermissionIfConfigured(Permission.VIEW_CLINICAL_RECORDS);
        return repository.findAllergiesByPatient(actor == null ? 1 : actor.getBranchId(), patientId);
    }

    public VitalSign recordVitalSign(VitalSign vital) {
        User actor = requirePermissionIfConfigured(Permission.RECORD_VITALS);
        if (vital == null || vital.getPatientId() <= 0) throw new ValidationException("Valid patient ID is required.");
        if (vital.getObservationType() == null || vital.getObservationType().isBlank()) {
            throw new ValidationException("Observation type is required.");
        }
        if (vital.getMeasurementValue() == null || vital.getMeasurementValue().isBlank()) {
            throw new ValidationException("Measurement value is required.");
        }
        if (vital.getUnit() == null || vital.getUnit().isBlank()) {
            throw new ValidationException("Unit of measurement is required.");
        }
        String type = vital.getObservationType().trim().toUpperCase();
        String unit = vital.getUnit().trim();
        if (VALID_VITAL_UNITS.containsKey(type) && !VALID_VITAL_UNITS.get(type).contains(unit)) {
            throw new ValidationException("Invalid unit '" + unit + "' for " + type
                    + ". Expected one of: " + VALID_VITAL_UNITS.get(type));
        }
        vital.setObservationType(type);
        vital.setUnit(unit);
        vital.setBranchId(actor == null ? 1 : actor.getBranchId());
        return repository.recordVitalSign(vital, actor, auditRepository);
    }

    public List<VitalSign> getVitalsForPatient(int patientId) {
        User actor = requirePermissionIfConfigured(Permission.VIEW_CLINICAL_RECORDS);
        return repository.findVitalsByPatient(actor == null ? 1 : actor.getBranchId(), patientId);
    }

    public MedicalDischargeSummary createDischargeSummary(MedicalDischargeSummary sum) {
        User actor = requirePermissionIfConfigured(Permission.CREATE_MEDICAL_DISCHARGE_SUMMARY);
        if (sum == null || sum.getPatientId() <= 0 || sum.getAdmissionId() <= 0 || sum.getTreatingDoctorId() <= 0) {
            throw new ValidationException("Valid patient, admission, and treating doctor IDs are required.");
        }
        if (sum.getRecordedDiagnoses() == null || sum.getRecordedDiagnoses().isBlank()
                || sum.getTreatmentSummary() == null || sum.getTreatmentSummary().isBlank()
                || sum.getConditionAtDischarge() == null || sum.getConditionAtDischarge().isBlank()) {
            throw new ValidationException("Diagnoses, treatment summary, and condition at discharge are required.");
        }
        sum.setBranchId(actor == null ? 1 : actor.getBranchId());
        return repository.createDischargeSummary(sum, actor);
    }

    public MedicalDischargeSummary finalizeDischargeSummary(int summaryId) {
        User actor = requirePermissionIfConfigured(Permission.FINALIZE_MEDICAL_DISCHARGE_SUMMARY);
        return repository.finalizeDischargeSummary(actor == null ? 1 : actor.getBranchId(), summaryId, actor, auditRepository);
    }

    public ClinicalDocument storeClinicalDocument(int patientId, Integer encounterId, String docType, Path sourceFile, String notes) {
        User actor = requirePermissionIfConfigured(Permission.MANAGE_CLINICAL_DOCUMENTS);
        try {
            if (sourceFile == null || !Files.exists(sourceFile) || !Files.isRegularFile(sourceFile)) {
                throw new ValidationException("Source file does not exist.");
            }
            String origName = sourceFile.getFileName().toString();
            if (origName.contains("..") || origName.contains("/") || origName.contains("\\")) {
                throw new ValidationException("Invalid filename (path traversal rejected).");
            }
            int dot = origName.lastIndexOf('.');
            String ext = dot >= 0 ? origName.substring(dot).toLowerCase() : "";
            if (!ALLOWED_EXTENSIONS.contains(ext)) {
                throw new ValidationException("Unsupported document type '" + ext + "'. Allowed: " + ALLOWED_EXTENSIONS);
            }
            long size = Files.size(sourceFile);
            if (size <= 0 || size > MAX_DOC_BYTES) {
                throw new ValidationException("Document size must be between 1 byte and 5 MB.");
            }

            Path baseDir = Paths.get("clinical_docs", String.valueOf(patientId)).toAbsolutePath().normalize();
            Files.createDirectories(baseDir);
            if (Files.getFileStore(baseDir).supportsFileAttributeView("posix")) {
                Files.setPosixFilePermissions(baseDir, PosixFilePermissions.fromString("rwx------"));
            }
            String uid = "DOC-" + UUID.randomUUID().toString().substring(0, 12).toUpperCase();
            Path target = baseDir.resolve(uid + ext).normalize();
            if (!target.startsWith(baseDir)) {
                throw new ValidationException("Path traversal detected.");
            }
            byte[] bytes = Files.readAllBytes(sourceFile);
            Files.write(target, bytes);
            if (Files.getFileStore(target).supportsFileAttributeView("posix")) {
                Files.setPosixFilePermissions(target, PosixFilePermissions.fromString("rw-------"));
            }

            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest(bytes);
            StringBuilder hex = new StringBuilder();
            for (byte b : digest) hex.append(String.format("%02x", b));

            ClinicalDocument doc = new ClinicalDocument();
            doc.setBranchId(actor == null ? 1 : actor.getBranchId());
            doc.setDocumentUid(uid);
            doc.setPatientId(patientId);
            doc.setEncounterId(encounterId);
            doc.setDocumentType(docType == null || docType.isBlank() ? "EXTERNAL_REPORT" : docType.trim().toUpperCase());
            doc.setOriginalFilename(origName);
            doc.setStoredPath(target.toString());
            doc.setMimeType(ext.equals(".pdf") ? "application/pdf" : ext.equals(".txt") ? "text/plain" : "image/" + ext.substring(1));
            doc.setFileSizeBytes(size);
            doc.setSha256Hash(hex.toString());
            doc.setNotes(notes);
            return repository.registerDocument(doc, actor, auditRepository);
        } catch (ValidationException ve) {
            throw ve;
        } catch (Exception e) {
            throw new com.hms.exception.HmsException("Failed to store clinical document.", e);
        }
    }

    public List<ClinicalDocument> getDocumentsForPatient(int patientId) {
        User actor = requirePermissionIfConfigured(Permission.VIEW_CLINICAL_RECORDS);
        int branchId = actor == null ? 1 : actor.getBranchId();
        if (auditRepository != null && actor != null) {
            auditRepository.insert(branchId, actor.getUserId(), actor.getUsername(),
                    AuditAction.CLINICAL_DOCUMENT_VIEWED.name(), "CLINICAL_DOCUMENT", String.valueOf(patientId),
                    AuditOutcome.SUCCESS, "listed docs");
        }
        return repository.findDocumentsByPatient(branchId, patientId);
    }

    public List<ClinicalEncounter> getEncountersForPatient(int patientId) {
        User actor = requirePermissionIfConfigured(Permission.VIEW_CLINICAL_RECORDS);
        return repository.findEncountersByPatient(actor == null ? 1 : actor.getBranchId(), patientId);
    }

    public ClinicalOperationalSummary getOperationalSummary() {
        User actor = requirePermissionIfConfigured(Permission.VIEW_CLINICAL_REPORTS);
        return repository.getOperationalSummary(actor == null ? 1 : actor.getBranchId());
    }

    private User requirePermissionIfConfigured(Permission permission) {
        if (authService == null) return null;
        authService.requirePermission(permission);
        return authService.getCurrentUser();
    }
}
