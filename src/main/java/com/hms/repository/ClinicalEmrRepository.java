package com.hms.repository;

import com.hms.config.DatabaseConfig;
import com.hms.exception.DatabaseException;
import com.hms.exception.ResourceNotFoundException;
import com.hms.exception.ValidationException;
import com.hms.model.*;

import java.math.BigDecimal;
import java.sql.*;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public class ClinicalEmrRepository {

    public ClinicalEncounter openEncounter(ClinicalEncounter enc, User actor, AuditRepository auditRepo) {
        String encNo = "ENC-" + LocalDate.now().format(DateTimeFormatter.BASIC_ISO_DATE) + "-"
                + UUID.randomUUID().toString().substring(0, 6).toUpperCase();
        enc.setEncounterNo(encNo);
        String sql = """
                INSERT INTO clinical_encounters (
                    branch_id, encounter_no, patient_id, doctor_id, appointment_id,
                    admission_id, encounter_type, status, responsible_user_id
                ) VALUES (?, ?, ?, ?, ?, ?, ?, 'OPEN', ?)
                RETURNING encounter_id, started_at, created_at, updated_at
                """;
        try (Connection conn = DatabaseConfig.getConnection()) {
            conn.setAutoCommit(false);
            try {
                try (PreparedStatement ps = conn.prepareStatement(sql)) {
                    ps.setInt(1, enc.getBranchId());
                    ps.setString(2, encNo);
                    ps.setInt(3, enc.getPatientId());
                    ps.setInt(4, enc.getDoctorId());
                    if (enc.getAppointmentId() == null) ps.setNull(5, Types.INTEGER); else ps.setInt(5, enc.getAppointmentId());
                    if (enc.getAdmissionId() == null) ps.setNull(6, Types.INTEGER); else ps.setInt(6, enc.getAdmissionId());
                    ps.setString(7, enc.getEncounterType());
                    ps.setInt(8, actor.getUserId());
                    try (ResultSet rs = ps.executeQuery()) {
                        if (rs.next()) {
                            enc.setEncounterId(rs.getInt("encounter_id"));
                            enc.setStartedAt(rs.getObject("started_at", OffsetDateTime.class));
                            enc.setCreatedAt(rs.getObject("created_at", OffsetDateTime.class));
                            enc.setUpdatedAt(rs.getObject("updated_at", OffsetDateTime.class));
                        }
                    }
                }
                if (auditRepo != null) {
                    auditRepo.insert(conn, enc.getBranchId(), actor.getUserId(), actor.getUsername(),
                            AuditAction.CLINICAL_ENCOUNTER_CREATED.name(), "ENCOUNTER", encNo,
                            AuditOutcome.SUCCESS, "patientId=" + enc.getPatientId() + ",type=" + enc.getEncounterType());
                }
                conn.commit();
                return enc;
            } catch (SQLException | RuntimeException e) {
                conn.rollback();
                if (e instanceof SQLException sqlEx && "23505".equals(sqlEx.getSQLState())) {
                    throw new ValidationException("An open clinical encounter already exists for this appointment or admission.");
                }
                throw e;
            } finally {
                conn.setAutoCommit(true);
            }
        } catch (SQLException e) {
            throw new DatabaseException("Failed to open clinical encounter.", e);
        }
    }

    public Optional<ClinicalEncounter> findEncounterById(int branchId, int encounterId) {
        String sql = "SELECT * FROM clinical_encounters WHERE branch_id = ? AND encounter_id = ?";
        try (Connection conn = DatabaseConfig.getConnection();
                PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, branchId);
            ps.setInt(2, encounterId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(mapEncounter(rs)) : Optional.empty();
            }
        } catch (SQLException e) {
            throw new DatabaseException("Failed to load clinical encounter.", e);
        }
    }

    public List<ClinicalEncounter> findEncountersByPatient(int branchId, int patientId) {
        String sql = "SELECT * FROM clinical_encounters WHERE branch_id = ? AND patient_id = ? ORDER BY started_at DESC";
        List<ClinicalEncounter> list = new ArrayList<>();
        try (Connection conn = DatabaseConfig.getConnection();
                PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, branchId);
            ps.setInt(2, patientId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) list.add(mapEncounter(rs));
            }
            return list;
        } catch (SQLException e) {
            throw new DatabaseException("Failed to load patient encounters.", e);
        }
    }

    public ClinicalNote createNoteDraft(ClinicalNote note, User actor, AuditRepository auditRepo) {
        String sql = """
                INSERT INTO clinical_notes (
                    branch_id, encounter_id, patient_id, version_no, status,
                    chief_complaint, history_of_present_illness, past_medical_history,
                    surgical_history, family_history, social_history, examination_findings,
                    assessment, recorded_diagnosis, treatment_plan, follow_up_instructions,
                    notes_text, authored_by
                ) VALUES (?, ?, ?, 1, 'DRAFT', ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                RETURNING note_id, created_at, updated_at
                """;
        try (Connection conn = DatabaseConfig.getConnection()) {
            conn.setAutoCommit(false);
            try {
                try (PreparedStatement ps = conn.prepareStatement(sql)) {
                    ps.setInt(1, note.getBranchId());
                    ps.setInt(2, note.getEncounterId());
                    ps.setInt(3, note.getPatientId());
                    ps.setString(4, note.getChiefComplaint());
                    ps.setString(5, note.getHistoryOfPresentIllness());
                    ps.setString(6, note.getPastMedicalHistory());
                    ps.setString(7, note.getSurgicalHistory());
                    ps.setString(8, note.getFamilyHistory());
                    ps.setString(9, note.getSocialHistory());
                    ps.setString(10, note.getExaminationFindings());
                    ps.setString(11, note.getAssessment());
                    ps.setString(12, note.getRecordedDiagnosis());
                    ps.setString(13, note.getTreatmentPlan());
                    ps.setString(14, note.getFollowUpInstructions());
                    ps.setString(15, note.getNotesText());
                    ps.setInt(16, actor.getUserId());
                    try (ResultSet rs = ps.executeQuery()) {
                        if (rs.next()) {
                            note.setNoteId(rs.getInt("note_id"));
                            note.setCreatedAt(rs.getObject("created_at", OffsetDateTime.class));
                            note.setUpdatedAt(rs.getObject("updated_at", OffsetDateTime.class));
                        }
                    }
                }
                if (auditRepo != null) {
                    auditRepo.insert(conn, note.getBranchId(), actor.getUserId(), actor.getUsername(),
                            AuditAction.CLINICAL_NOTE_CREATED.name(), "CLINICAL_NOTE", String.valueOf(note.getNoteId()),
                            AuditOutcome.SUCCESS, "encId=" + note.getEncounterId() + ",v=1");
                }
                conn.commit();
                return note;
            } catch (SQLException | RuntimeException e) {
                conn.rollback();
                throw e;
            } finally {
                conn.setAutoCommit(true);
            }
        } catch (SQLException e) {
            throw new DatabaseException("Failed to create clinical note.", e);
        }
    }

    public ClinicalNote finalizeNote(int branchId, int noteId, User clinician, AuditRepository auditRepo) {
        try (Connection conn = DatabaseConfig.getConnection()) {
            conn.setAutoCommit(false);
            try {
                ClinicalNote current;
                try (PreparedStatement ps = conn.prepareStatement(
                        "SELECT * FROM clinical_notes WHERE branch_id = ? AND note_id = ? FOR UPDATE")) {
                    ps.setInt(1, branchId);
                    ps.setInt(2, noteId);
                    try (ResultSet rs = ps.executeQuery()) {
                        if (!rs.next()) throw new ResourceNotFoundException("Clinical note not found.");
                        current = mapNote(rs);
                    }
                }
                if (!"DRAFT".equals(current.getStatus())) {
                    throw new ValidationException("Only DRAFT clinical notes can be finalized (current: " + current.getStatus() + ").");
                }
                try (PreparedStatement ps = conn.prepareStatement("""
                        UPDATE clinical_notes
                        SET status = 'SIGNED', signed_by = ?, signed_at = CURRENT_TIMESTAMP, updated_at = CURRENT_TIMESTAMP
                        WHERE note_id = ?
                        RETURNING signed_at
                        """)) {
                    ps.setInt(1, clinician.getUserId());
                    ps.setInt(2, noteId);
                    try (ResultSet rs = ps.executeQuery()) {
                        if (rs.next()) current.setSignedAt(rs.getObject("signed_at", OffsetDateTime.class));
                    }
                }
                try (PreparedStatement ps = conn.prepareStatement("""
                        UPDATE clinical_encounters
                        SET status = 'SIGNED', completed_at = COALESCE(completed_at, CURRENT_TIMESTAMP), updated_at = CURRENT_TIMESTAMP
                        WHERE encounter_id = ? AND status IN ('OPEN', 'IN_PROGRESS')
                        """)) {
                    ps.setInt(1, current.getEncounterId());
                    ps.executeUpdate();
                }
                current.setStatus("SIGNED");
                current.setSignedBy(clinician.getUserId());
                if (auditRepo != null) {
                    auditRepo.insert(conn, branchId, clinician.getUserId(), clinician.getUsername(),
                            AuditAction.CLINICAL_NOTE_FINALIZED.name(), "CLINICAL_NOTE", String.valueOf(noteId),
                            AuditOutcome.SUCCESS, "encId=" + current.getEncounterId() + ",v=" + current.getVersionNo());
                }
                conn.commit();
                return current;
            } catch (SQLException | RuntimeException e) {
                conn.rollback();
                throw e;
            } finally {
                conn.setAutoCommit(true);
            }
        } catch (SQLException e) {
            throw new DatabaseException("Failed to finalize clinical note.", e);
        }
    }

    public ClinicalNote amendSignedNote(
            int branchId, int parentNoteId, ClinicalNote updatedFields, String amendmentReason,
            User clinician, AuditRepository auditRepo) {
        try (Connection conn = DatabaseConfig.getConnection()) {
            conn.setAutoCommit(false);
            try {
                ClinicalNote parent;
                try (PreparedStatement ps = conn.prepareStatement(
                        "SELECT * FROM clinical_notes WHERE branch_id = ? AND note_id = ? FOR UPDATE")) {
                    ps.setInt(1, branchId);
                    ps.setInt(2, parentNoteId);
                    try (ResultSet rs = ps.executeQuery()) {
                        if (!rs.next()) throw new ResourceNotFoundException("Clinical note not found.");
                        parent = mapNote(rs);
                    }
                }
                if ("DRAFT".equals(parent.getStatus())) {
                    throw new ValidationException("Draft notes should be finalized before creating formal amendments.");
                }

                // Preserve prior note row immutably, mark status AMENDED only as superseded pointer
                try (PreparedStatement ps = conn.prepareStatement(
                        "UPDATE clinical_notes SET status = 'AMENDED', updated_at = CURRENT_TIMESTAMP WHERE note_id = ?")) {
                    ps.setInt(1, parentNoteId);
                    ps.executeUpdate();
                }

                ClinicalNote next = new ClinicalNote();
                next.setBranchId(branchId);
                next.setEncounterId(parent.getEncounterId());
                next.setPatientId(parent.getPatientId());
                next.setVersionNo(parent.getVersionNo() + 1);
                next.setStatus("SIGNED");
                next.setChiefComplaint(orFallback(updatedFields.getChiefComplaint(), parent.getChiefComplaint()));
                next.setHistoryOfPresentIllness(orFallback(updatedFields.getHistoryOfPresentIllness(), parent.getHistoryOfPresentIllness()));
                next.setExaminationFindings(orFallback(updatedFields.getExaminationFindings(), parent.getExaminationFindings()));
                next.setAssessment(orFallback(updatedFields.getAssessment(), parent.getAssessment()));
                next.setRecordedDiagnosis(orFallback(updatedFields.getRecordedDiagnosis(), parent.getRecordedDiagnosis()));
                next.setTreatmentPlan(orFallback(updatedFields.getTreatmentPlan(), parent.getTreatmentPlan()));
                next.setFollowUpInstructions(orFallback(updatedFields.getFollowUpInstructions(), parent.getFollowUpInstructions()));
                next.setNotesText(orFallback(updatedFields.getNotesText(), parent.getNotesText()));
                next.setAmendmentReason(amendmentReason);
                next.setParentNoteId(parentNoteId);
                next.setAuthoredBy(clinician.getUserId());
                next.setSignedBy(clinician.getUserId());

                try (PreparedStatement ps = conn.prepareStatement("""
                        INSERT INTO clinical_notes (
                            branch_id, encounter_id, patient_id, version_no, status,
                            chief_complaint, history_of_present_illness, examination_findings,
                            assessment, recorded_diagnosis, treatment_plan, follow_up_instructions,
                            notes_text, amendment_reason, parent_note_id, authored_by, signed_by, signed_at
                        ) VALUES (?, ?, ?, ?, 'SIGNED', ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, CURRENT_TIMESTAMP)
                        RETURNING note_id, signed_at, created_at
                        """)) {
                    ps.setInt(1, branchId);
                    ps.setInt(2, next.getEncounterId());
                    ps.setInt(3, next.getPatientId());
                    ps.setInt(4, next.getVersionNo());
                    ps.setString(5, next.getChiefComplaint());
                    ps.setString(6, next.getHistoryOfPresentIllness());
                    ps.setString(7, next.getExaminationFindings());
                    ps.setString(8, next.getAssessment());
                    ps.setString(9, next.getRecordedDiagnosis());
                    ps.setString(10, next.getTreatmentPlan());
                    ps.setString(11, next.getFollowUpInstructions());
                    ps.setString(12, next.getNotesText());
                    ps.setString(13, amendmentReason);
                    ps.setInt(14, parentNoteId);
                    ps.setInt(15, clinician.getUserId());
                    ps.setInt(16, clinician.getUserId());
                    try (ResultSet rs = ps.executeQuery()) {
                        if (rs.next()) {
                            next.setNoteId(rs.getInt("note_id"));
                            next.setSignedAt(rs.getObject("signed_at", OffsetDateTime.class));
                            next.setCreatedAt(rs.getObject("created_at", OffsetDateTime.class));
                        }
                    }
                }

                if (auditRepo != null) {
                    auditRepo.insert(conn, branchId, clinician.getUserId(), clinician.getUsername(),
                            AuditAction.CLINICAL_NOTE_AMENDED.name(), "CLINICAL_NOTE", String.valueOf(next.getNoteId()),
                            AuditOutcome.SUCCESS, "parent=" + parentNoteId + ",v=" + next.getVersionNo());
                }
                conn.commit();
                return next;
            } catch (SQLException | RuntimeException e) {
                conn.rollback();
                throw e;
            } finally {
                conn.setAutoCommit(true);
            }
        } catch (SQLException e) {
            throw new DatabaseException("Failed to amend clinical note.", e);
        }
    }

    public List<ClinicalNote> findNotesByPatient(int branchId, int patientId) {
        String sql = "SELECT * FROM clinical_notes WHERE branch_id = ? AND patient_id = ? ORDER BY created_at DESC, version_no DESC";
        List<ClinicalNote> list = new ArrayList<>();
        try (Connection conn = DatabaseConfig.getConnection();
                PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, branchId);
            ps.setInt(2, patientId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) list.add(mapNote(rs));
            }
            return list;
        } catch (SQLException e) {
            throw new DatabaseException("Failed to load clinical notes.", e);
        }
    }

    public PatientAllergy recordAllergy(PatientAllergy a, User actor, AuditRepository auditRepo) {
        String sql = """
                INSERT INTO patient_allergies (
                    branch_id, patient_id, record_status, allergen, reaction_description,
                    severity, verification_status, recorded_by, is_active, correction_notes
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, TRUE, ?)
                RETURNING allergy_id, recorded_at, updated_at
                """;
        try (Connection conn = DatabaseConfig.getConnection()) {
            conn.setAutoCommit(false);
            try {
                try (PreparedStatement ps = conn.prepareStatement(sql)) {
                    ps.setInt(1, a.getBranchId());
                    ps.setInt(2, a.getPatientId());
                    ps.setString(3, a.getRecordStatus());
                    ps.setString(4, a.getAllergen());
                    ps.setString(5, a.getReactionDescription());
                    ps.setString(6, a.getSeverity());
                    ps.setString(7, a.getVerificationStatus());
                    ps.setInt(8, actor.getUserId());
                    ps.setString(9, a.getCorrectionNotes());
                    try (ResultSet rs = ps.executeQuery()) {
                        if (rs.next()) {
                            a.setAllergyId(rs.getInt("allergy_id"));
                            a.setRecordedAt(rs.getObject("recorded_at", OffsetDateTime.class));
                            a.setUpdatedAt(rs.getObject("updated_at", OffsetDateTime.class));
                        }
                    }
                }
                if (auditRepo != null) {
                    auditRepo.insert(conn, a.getBranchId(), actor.getUserId(), actor.getUsername(),
                            AuditAction.ALLERGY_RECORD_UPDATED.name(), "PATIENT_ALLERGY", String.valueOf(a.getAllergyId()),
                            AuditOutcome.SUCCESS, "patientId=" + a.getPatientId() + ",status=" + a.getRecordStatus());
                }
                conn.commit();
                return a;
            } catch (SQLException | RuntimeException e) {
                conn.rollback();
                throw e;
            } finally {
                conn.setAutoCommit(true);
            }
        } catch (SQLException e) {
            throw new DatabaseException("Failed to record patient allergy.", e);
        }
    }

    public List<PatientAllergy> findAllergiesByPatient(int branchId, int patientId) {
        String sql = "SELECT * FROM patient_allergies WHERE branch_id = ? AND patient_id = ? AND is_active = TRUE ORDER BY recorded_at DESC";
        List<PatientAllergy> list = new ArrayList<>();
        try (Connection conn = DatabaseConfig.getConnection();
                PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, branchId);
            ps.setInt(2, patientId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) list.add(mapAllergy(rs));
            }
            return list;
        } catch (SQLException e) {
            throw new DatabaseException("Failed to load patient allergies.", e);
        }
    }

    public VitalSign recordVitalSign(VitalSign v, User actor, AuditRepository auditRepo) {
        String sql = """
                INSERT INTO vital_signs (
                    branch_id, patient_id, encounter_id, admission_id, observation_type,
                    measurement_value, unit, recorded_by
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                RETURNING vital_id, recorded_at
                """;
        try (Connection conn = DatabaseConfig.getConnection()) {
            conn.setAutoCommit(false);
            try {
                try (PreparedStatement ps = conn.prepareStatement(sql)) {
                    ps.setInt(1, v.getBranchId());
                    ps.setInt(2, v.getPatientId());
                    if (v.getEncounterId() == null) ps.setNull(3, Types.INTEGER); else ps.setInt(3, v.getEncounterId());
                    if (v.getAdmissionId() == null) ps.setNull(4, Types.INTEGER); else ps.setInt(4, v.getAdmissionId());
                    ps.setString(5, v.getObservationType());
                    ps.setString(6, v.getMeasurementValue());
                    ps.setString(7, v.getUnit());
                    ps.setInt(8, actor.getUserId());
                    try (ResultSet rs = ps.executeQuery()) {
                        if (rs.next()) {
                            v.setVitalId(rs.getInt("vital_id"));
                            v.setRecordedAt(rs.getObject("recorded_at", OffsetDateTime.class));
                        }
                    }
                }
                if (auditRepo != null) {
                    auditRepo.insert(conn, v.getBranchId(), actor.getUserId(), actor.getUsername(),
                            AuditAction.VITAL_SIGNS_RECORDED.name(), "VITAL_SIGN", String.valueOf(v.getVitalId()),
                            AuditOutcome.SUCCESS, "patientId=" + v.getPatientId() + ",type=" + v.getObservationType());
                }
                conn.commit();
                return v;
            } catch (SQLException | RuntimeException e) {
                conn.rollback();
                throw e;
            } finally {
                conn.setAutoCommit(true);
            }
        } catch (SQLException e) {
            throw new DatabaseException("Failed to record vital sign.", e);
        }
    }

    public List<VitalSign> findVitalsByPatient(int branchId, int patientId) {
        String sql = "SELECT * FROM vital_signs WHERE branch_id = ? AND patient_id = ? ORDER BY recorded_at ASC";
        List<VitalSign> list = new ArrayList<>();
        try (Connection conn = DatabaseConfig.getConnection();
                PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, branchId);
            ps.setInt(2, patientId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) list.add(mapVital(rs));
            }
            return list;
        } catch (SQLException e) {
            throw new DatabaseException("Failed to load vital signs.", e);
        }
    }

    public MedicalDischargeSummary createDischargeSummary(MedicalDischargeSummary s, User actor) {
        String sumNo = "MDS-" + LocalDate.now().format(DateTimeFormatter.BASIC_ISO_DATE) + "-"
                + UUID.randomUUID().toString().substring(0, 6).toUpperCase();
        s.setSummaryNo(sumNo);
        String sql = """
                INSERT INTO medical_discharge_summaries (
                    branch_id, summary_no, patient_id, admission_id, treating_doctor_id,
                    authored_by, version_no, status, recorded_diagnoses, treatment_summary,
                    procedures_performed, lab_findings, condition_at_discharge,
                    discharge_medications, follow_up_instructions, warning_signs
                ) VALUES (?, ?, ?, ?, ?, ?, 1, 'DRAFT', ?, ?, ?, ?, ?, ?, ?, ?)
                RETURNING summary_id, created_at, updated_at
                """;
        try (Connection conn = DatabaseConfig.getConnection();
                PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, s.getBranchId());
            ps.setString(2, sumNo);
            ps.setInt(3, s.getPatientId());
            ps.setInt(4, s.getAdmissionId());
            ps.setInt(5, s.getTreatingDoctorId());
            ps.setInt(6, actor.getUserId());
            ps.setString(7, s.getRecordedDiagnoses());
            ps.setString(8, s.getTreatmentSummary());
            ps.setString(9, s.getProceduresPerformed());
            ps.setString(10, s.getLabFindings());
            ps.setString(11, s.getConditionAtDischarge());
            ps.setString(12, s.getDischargeMedications());
            ps.setString(13, s.getFollowUpInstructions());
            ps.setString(14, s.getWarningSigns());
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    s.setSummaryId(rs.getInt("summary_id"));
                    s.setCreatedAt(rs.getObject("created_at", OffsetDateTime.class));
                    s.setUpdatedAt(rs.getObject("updated_at", OffsetDateTime.class));
                }
            }
            return s;
        } catch (SQLException e) {
            throw new DatabaseException("Failed to create medical discharge summary.", e);
        }
    }

    public MedicalDischargeSummary finalizeDischargeSummary(int branchId, int summaryId, User clinician, AuditRepository auditRepo) {
        try (Connection conn = DatabaseConfig.getConnection()) {
            conn.setAutoCommit(false);
            try {
                MedicalDischargeSummary cur;
                try (PreparedStatement ps = conn.prepareStatement(
                        "SELECT * FROM medical_discharge_summaries WHERE branch_id = ? AND summary_id = ? FOR UPDATE")) {
                    ps.setInt(1, branchId);
                    ps.setInt(2, summaryId);
                    try (ResultSet rs = ps.executeQuery()) {
                        if (!rs.next()) throw new ResourceNotFoundException("Medical discharge summary not found.");
                        cur = mapSummary(rs);
                    }
                }
                if (!"DRAFT".equals(cur.getStatus())) {
                    throw new ValidationException("Only DRAFT summaries can be finalized.");
                }
                try (PreparedStatement ps = conn.prepareStatement("""
                        UPDATE medical_discharge_summaries
                        SET status = 'FINALIZED', finalized_at = CURRENT_TIMESTAMP, updated_at = CURRENT_TIMESTAMP
                        WHERE summary_id = ?
                        RETURNING finalized_at
                        """)) {
                    ps.setInt(1, summaryId);
                    try (ResultSet rs = ps.executeQuery()) {
                        if (rs.next()) cur.setFinalizedAt(rs.getObject("finalized_at", OffsetDateTime.class));
                    }
                }
                cur.setStatus("FINALIZED");
                if (auditRepo != null) {
                    auditRepo.insert(conn, branchId, clinician.getUserId(), clinician.getUsername(),
                            AuditAction.MEDICAL_DISCHARGE_SUMMARY_FINALIZED.name(), "MEDICAL_DISCHARGE_SUMMARY",
                            cur.getSummaryNo(), AuditOutcome.SUCCESS, "admId=" + cur.getAdmissionId());
                }
                conn.commit();
                return cur;
            } catch (SQLException | RuntimeException e) {
                conn.rollback();
                throw e;
            } finally {
                conn.setAutoCommit(true);
            }
        } catch (SQLException e) {
            throw new DatabaseException("Failed to finalize medical discharge summary.", e);
        }
    }

    public ClinicalDocument registerDocument(ClinicalDocument doc, User actor, AuditRepository auditRepo) {
        String sql = """
                INSERT INTO clinical_documents (
                    branch_id, document_uid, patient_id, encounter_id, document_type,
                    original_filename, stored_path, mime_type, file_size_bytes, sha256_hash, uploaded_by, notes
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                RETURNING document_id, uploaded_at
                """;
        try (Connection conn = DatabaseConfig.getConnection()) {
            conn.setAutoCommit(false);
            try {
                try (PreparedStatement ps = conn.prepareStatement(sql)) {
                    ps.setInt(1, doc.getBranchId());
                    ps.setString(2, doc.getDocumentUid());
                    ps.setInt(3, doc.getPatientId());
                    if (doc.getEncounterId() == null) ps.setNull(4, Types.INTEGER); else ps.setInt(4, doc.getEncounterId());
                    ps.setString(5, doc.getDocumentType());
                    ps.setString(6, doc.getOriginalFilename());
                    ps.setString(7, doc.getStoredPath());
                    ps.setString(8, doc.getMimeType());
                    ps.setLong(9, doc.getFileSizeBytes());
                    ps.setString(10, doc.getSha256Hash());
                    ps.setInt(11, actor.getUserId());
                    ps.setString(12, doc.getNotes());
                    try (ResultSet rs = ps.executeQuery()) {
                        if (rs.next()) {
                            doc.setDocumentId(rs.getInt("document_id"));
                            doc.setUploadedAt(rs.getObject("uploaded_at", OffsetDateTime.class));
                        }
                    }
                }
                if (auditRepo != null) {
                    auditRepo.insert(conn, doc.getBranchId(), actor.getUserId(), actor.getUsername(),
                            AuditAction.CLINICAL_DOCUMENT_UPLOADED.name(), "CLINICAL_DOCUMENT", doc.getDocumentUid(),
                            AuditOutcome.SUCCESS, "patientId=" + doc.getPatientId());
                }
                conn.commit();
                return doc;
            } catch (SQLException | RuntimeException e) {
                conn.rollback();
                throw e;
            } finally {
                conn.setAutoCommit(true);
            }
        } catch (SQLException e) {
            throw new DatabaseException("Failed to register clinical document.", e);
        }
    }

    public List<ClinicalDocument> findDocumentsByPatient(int branchId, int patientId) {
        String sql = "SELECT * FROM clinical_documents WHERE branch_id = ? AND patient_id = ? ORDER BY uploaded_at DESC";
        List<ClinicalDocument> list = new ArrayList<>();
        try (Connection conn = DatabaseConfig.getConnection();
                PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, branchId);
            ps.setInt(2, patientId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) list.add(mapDoc(rs));
            }
            return list;
        } catch (SQLException e) {
            throw new DatabaseException("Failed to load clinical documents.", e);
        }
    }

    public ClinicalOperationalSummary getOperationalSummary(int branchId) {
        try (Connection conn = DatabaseConfig.getConnection()) {
            long completedEnc = queryLong(conn, "SELECT COUNT(*) FROM clinical_encounters WHERE branch_id = ? AND status IN ('SIGNED','CLOSED')", branchId);
            long pendingNotes = queryLong(conn, "SELECT COUNT(*) FROM clinical_notes WHERE branch_id = ? AND status = 'DRAFT'", branchId);
            long pendingLab = queryLong(conn, "SELECT COUNT(*) FROM lab_orders WHERE branch_id = ? AND status NOT IN ('RELEASED','CANCELLED')", branchId);
            long awaitingSpec = queryLong(conn, "SELECT COUNT(*) FROM lab_specimens WHERE branch_id = ? AND status = 'COLLECTED'", branchId);
            long awaitingVer = queryLong(conn, "SELECT COUNT(*) FROM lab_results WHERE branch_id = ? AND status = 'DRAFT'", branchId);
            long releasedLab = queryLong(conn, "SELECT COUNT(*) FROM lab_orders WHERE branch_id = ? AND status = 'RELEASED'", branchId);
            BigDecimal avgTat = BigDecimal.ZERO;
            try (PreparedStatement ps = conn.prepareStatement("""
                    SELECT COALESCE(AVG(EXTRACT(EPOCH FROM (lr.released_at - lo.ordered_at)) / 3600.0), 0)
                    FROM lab_results lr
                    JOIN lab_orders lo ON lr.order_id = lo.order_id
                    WHERE lo.branch_id = ? AND lr.released_at IS NOT NULL
                    """)) {
                ps.setInt(1, branchId);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) avgTat = rs.getBigDecimal(1).setScale(2, java.math.RoundingMode.HALF_UP);
                }
            }
            long pendingRx = queryLong(conn, "SELECT COUNT(*) FROM prescriptions WHERE branch_id = ? AND status = 'FINALIZED'", branchId);
            long partialRx = queryLong(conn, "SELECT COUNT(*) FROM prescriptions WHERE branch_id = ? AND status = 'PARTIALLY_DISPENSED'", branchId);
            long pendingDis = queryLong(conn, "SELECT COUNT(*) FROM medical_discharge_summaries WHERE branch_id = ? AND status = 'DRAFT'", branchId);
            return new ClinicalOperationalSummary(completedEnc, pendingNotes, pendingLab, awaitingSpec,
                    awaitingVer, releasedLab, avgTat, pendingRx, partialRx, pendingDis);
        } catch (SQLException e) {
            throw new DatabaseException("Failed to generate clinical operational summary.", e);
        }
    }

    private long queryLong(Connection conn, String sql, int branchId) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, branchId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getLong(1) : 0L;
            }
        }
    }

    private String orFallback(String preferred, String fallback) {
        return preferred != null && !preferred.isBlank() ? preferred : fallback;
    }

    private ClinicalEncounter mapEncounter(ResultSet rs) throws SQLException {
        ClinicalEncounter e = new ClinicalEncounter();
        e.setEncounterId(rs.getInt("encounter_id"));
        e.setBranchId(rs.getInt("branch_id"));
        e.setEncounterNo(rs.getString("encounter_no"));
        e.setPatientId(rs.getInt("patient_id"));
        e.setDoctorId(rs.getInt("doctor_id"));
        e.setAppointmentId(rs.getObject("appointment_id", Integer.class));
        e.setAdmissionId(rs.getObject("admission_id", Integer.class));
        e.setEncounterType(rs.getString("encounter_type"));
        e.setStartedAt(rs.getObject("started_at", OffsetDateTime.class));
        e.setCompletedAt(rs.getObject("completed_at", OffsetDateTime.class));
        e.setStatus(rs.getString("status"));
        e.setResponsibleUserId(rs.getObject("responsible_user_id", Integer.class));
        e.setCreatedAt(rs.getObject("created_at", OffsetDateTime.class));
        e.setUpdatedAt(rs.getObject("updated_at", OffsetDateTime.class));
        return e;
    }

    private ClinicalNote mapNote(ResultSet rs) throws SQLException {
        ClinicalNote n = new ClinicalNote();
        n.setNoteId(rs.getInt("note_id"));
        n.setBranchId(rs.getInt("branch_id"));
        n.setEncounterId(rs.getInt("encounter_id"));
        n.setPatientId(rs.getInt("patient_id"));
        n.setVersionNo(rs.getInt("version_no"));
        n.setStatus(rs.getString("status"));
        n.setChiefComplaint(rs.getString("chief_complaint"));
        n.setHistoryOfPresentIllness(rs.getString("history_of_present_illness"));
        n.setPastMedicalHistory(rs.getString("past_medical_history"));
        n.setSurgicalHistory(rs.getString("surgical_history"));
        n.setFamilyHistory(rs.getString("family_history"));
        n.setSocialHistory(rs.getString("social_history"));
        n.setExaminationFindings(rs.getString("examination_findings"));
        n.setAssessment(rs.getString("assessment"));
        n.setRecordedDiagnosis(rs.getString("recorded_diagnosis"));
        n.setTreatmentPlan(rs.getString("treatment_plan"));
        n.setFollowUpInstructions(rs.getString("follow_up_instructions"));
        n.setNotesText(rs.getString("notes_text"));
        n.setAmendmentReason(rs.getString("amendment_reason"));
        n.setParentNoteId(rs.getObject("parent_note_id", Integer.class));
        n.setAuthoredBy(rs.getInt("authored_by"));
        n.setSignedBy(rs.getObject("signed_by", Integer.class));
        n.setSignedAt(rs.getObject("signed_at", OffsetDateTime.class));
        n.setCreatedAt(rs.getObject("created_at", OffsetDateTime.class));
        n.setUpdatedAt(rs.getObject("updated_at", OffsetDateTime.class));
        return n;
    }

    private PatientAllergy mapAllergy(ResultSet rs) throws SQLException {
        PatientAllergy a = new PatientAllergy();
        a.setAllergyId(rs.getInt("allergy_id"));
        a.setBranchId(rs.getInt("branch_id"));
        a.setPatientId(rs.getInt("patient_id"));
        a.setRecordStatus(rs.getString("record_status"));
        a.setAllergen(rs.getString("allergen"));
        a.setReactionDescription(rs.getString("reaction_description"));
        a.setSeverity(rs.getString("severity"));
        a.setVerificationStatus(rs.getString("verification_status"));
        a.setRecordedBy(rs.getInt("recorded_by"));
        a.setRecordedAt(rs.getObject("recorded_at", OffsetDateTime.class));
        a.setActive(rs.getBoolean("is_active"));
        a.setCorrectionNotes(rs.getString("correction_notes"));
        a.setUpdatedAt(rs.getObject("updated_at", OffsetDateTime.class));
        return a;
    }

    private VitalSign mapVital(ResultSet rs) throws SQLException {
        VitalSign v = new VitalSign();
        v.setVitalId(rs.getInt("vital_id"));
        v.setBranchId(rs.getInt("branch_id"));
        v.setPatientId(rs.getInt("patient_id"));
        v.setEncounterId(rs.getObject("encounter_id", Integer.class));
        v.setAdmissionId(rs.getObject("admission_id", Integer.class));
        v.setObservationType(rs.getString("observation_type"));
        v.setMeasurementValue(rs.getString("measurement_value"));
        v.setUnit(rs.getString("unit"));
        v.setRecordedAt(rs.getObject("recorded_at", OffsetDateTime.class));
        v.setRecordedBy(rs.getInt("recorded_by"));
        v.setAmended(rs.getBoolean("is_amended"));
        v.setAmendmentReason(rs.getString("amendment_reason"));
        return v;
    }

    private MedicalDischargeSummary mapSummary(ResultSet rs) throws SQLException {
        MedicalDischargeSummary s = new MedicalDischargeSummary();
        s.setSummaryId(rs.getInt("summary_id"));
        s.setBranchId(rs.getInt("branch_id"));
        s.setSummaryNo(rs.getString("summary_no"));
        s.setPatientId(rs.getInt("patient_id"));
        s.setAdmissionId(rs.getInt("admission_id"));
        s.setTreatingDoctorId(rs.getInt("treating_doctor_id"));
        s.setAuthoredBy(rs.getInt("authored_by"));
        s.setVersionNo(rs.getInt("version_no"));
        s.setStatus(rs.getString("status"));
        s.setRecordedDiagnoses(rs.getString("recorded_diagnoses"));
        s.setTreatmentSummary(rs.getString("treatment_summary"));
        s.setProceduresPerformed(rs.getString("procedures_performed"));
        s.setLabFindings(rs.getString("lab_findings"));
        s.setConditionAtDischarge(rs.getString("condition_at_discharge"));
        s.setDischargeMedications(rs.getString("discharge_medications"));
        s.setFollowUpInstructions(rs.getString("follow_up_instructions"));
        s.setWarningSigns(rs.getString("warning_signs"));
        s.setAmendmentReason(rs.getString("amendment_reason"));
        s.setParentSummaryId(rs.getObject("parent_summary_id", Integer.class));
        s.setFinalizedAt(rs.getObject("finalized_at", OffsetDateTime.class));
        s.setCreatedAt(rs.getObject("created_at", OffsetDateTime.class));
        s.setUpdatedAt(rs.getObject("updated_at", OffsetDateTime.class));
        return s;
    }

    private ClinicalDocument mapDoc(ResultSet rs) throws SQLException {
        ClinicalDocument d = new ClinicalDocument();
        d.setDocumentId(rs.getInt("document_id"));
        d.setBranchId(rs.getInt("branch_id"));
        d.setDocumentUid(rs.getString("document_uid"));
        d.setPatientId(rs.getInt("patient_id"));
        d.setEncounterId(rs.getObject("encounter_id", Integer.class));
        d.setDocumentType(rs.getString("document_type"));
        d.setOriginalFilename(rs.getString("original_filename"));
        d.setStoredPath(rs.getString("stored_path"));
        d.setMimeType(rs.getString("mime_type"));
        d.setFileSizeBytes(rs.getLong("file_size_bytes"));
        d.setSha256Hash(rs.getString("sha256_hash"));
        d.setUploadedBy(rs.getInt("uploaded_by"));
        d.setUploadedAt(rs.getObject("uploaded_at", OffsetDateTime.class));
        d.setNotes(rs.getString("notes"));
        return d;
    }
}
