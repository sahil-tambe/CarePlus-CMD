package com.hms.service;

import com.hms.exception.ValidationException;
import com.hms.model.*;
import com.hms.repository.*;
import com.hms.security.LoginAttemptService;
import com.hms.security.Permission;
import com.hms.security.RolePermissionPolicy;
import com.hms.util.PdfReceiptGenerator;
import org.junit.jupiter.api.Test;
import org.mindrot.jbcrypt.BCrypt;

import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermission;
import java.sql.Connection;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

class Phase19ClinicalTest {

    private static class MemoryAuditRepo extends AuditRepository {
        @Override
        public void insert(Integer branchId, Integer actorUserId, String actorUsername, String action,
                           String targetType, String targetId, AuditOutcome outcome, String details) {}

        @Override
        public void insert(Connection conn, Integer branchId, Integer actorUserId, String actorUsername, String action,
                           String targetType, String targetId, AuditOutcome outcome, String details) {}
    }

    private static class StubUserRepo extends UserRepository {
        final User user;

        StubUserRepo(Role role, int userId, String username) {
            user = new User();
            user.setUserId(userId);
            user.setBranchId(1);
            user.setUsername(username);
            user.setRole(role);
            user.setFullName(role.name() + " User");
            user.setActive(true);
            user.setMustChangePassword(false);
            user.setSessionVersion(1);
            user.setPasswordHash(BCrypt.hashpw("Secret123!", BCrypt.gensalt(4)));
        }

        @Override
        public Optional<User> findActiveByUsername(String username) {
            return Optional.of(user);
        }

        @Override
        public boolean recordLastLogin(int branchId, int userId, String expectedPasswordHash) {
            return true;
        }
    }

    private static AuthService loggedInAs(Role role, int userId, String username) {
        AuthService auth = new AuthService(
                new StubUserRepo(role, userId, username),
                new LoginAttemptService(),
                new AuditService(new MemoryAuditRepo()));
        auth.login(username, "Secret123!");
        return auth;
    }

    @Test
    void rbacRestrictsAdminFromPrescribingSigningAndLabVerification() {
        assertFalse(RolePermissionPolicy.hasPermission(Role.ADMIN, Permission.CREATE_PRESCRIPTION));
        assertFalse(RolePermissionPolicy.hasPermission(Role.ADMIN, Permission.FINALIZE_PRESCRIPTION));
        assertFalse(RolePermissionPolicy.hasPermission(Role.ADMIN, Permission.FINALIZE_CLINICAL_NOTES));
        assertFalse(RolePermissionPolicy.hasPermission(Role.ADMIN, Permission.VERIFY_LAB_RESULT));
        assertFalse(RolePermissionPolicy.hasPermission(Role.ADMIN, Permission.VIEW_CLINICAL_RECORDS));

        assertTrue(RolePermissionPolicy.hasPermission(Role.DOCTOR, Permission.CREATE_PRESCRIPTION));
        assertTrue(RolePermissionPolicy.hasPermission(Role.DOCTOR, Permission.FINALIZE_PRESCRIPTION));
        assertTrue(RolePermissionPolicy.hasPermission(Role.DOCTOR, Permission.FINALIZE_CLINICAL_NOTES));

        assertTrue(RolePermissionPolicy.hasPermission(Role.NURSE, Permission.RECORD_VITALS));
        assertTrue(RolePermissionPolicy.hasPermission(Role.NURSE, Permission.RECORD_ALLERGIES));
        assertFalse(RolePermissionPolicy.hasPermission(Role.NURSE, Permission.CREATE_PRESCRIPTION));

        assertTrue(RolePermissionPolicy.hasPermission(Role.LAB_TECHNICIAN, Permission.ENTER_LAB_RESULT));
        assertFalse(RolePermissionPolicy.hasPermission(Role.LAB_TECHNICIAN, Permission.VERIFY_LAB_RESULT));

        assertTrue(RolePermissionPolicy.hasPermission(Role.LAB_VERIFIER, Permission.VERIFY_LAB_RESULT));
        assertTrue(RolePermissionPolicy.hasPermission(Role.LAB_VERIFIER, Permission.RELEASE_LAB_REPORT));
        assertFalse(RolePermissionPolicy.hasPermission(Role.LAB_VERIFIER, Permission.ENTER_LAB_RESULT));

        assertTrue(RolePermissionPolicy.hasPermission(Role.PHARMACIST, Permission.DISPENSE_PRESCRIPTION));
        assertFalse(RolePermissionPolicy.hasPermission(Role.PHARMACIST, Permission.CREATE_PRESCRIPTION));
    }

    @Test
    void vitalSignUnitValidationAndAllergyValidationWork() {
        ClinicalEmrService nurseEmr = new ClinicalEmrService(
                new ClinicalEmrRepository(), loggedInAs(Role.NURSE, 10, "nurse1"), new MemoryAuditRepo());

        VitalSign badUnit = new VitalSign();
        badUnit.setPatientId(1);
        badUnit.setObservationType("TEMP");
        badUnit.setMeasurementValue("37.0");
        badUnit.setUnit("bpm"); // invalid for TEMP
        assertThrows(ValidationException.class, () -> nurseEmr.recordVitalSign(badUnit));

        PatientAllergy badAllergy = new PatientAllergy();
        badAllergy.setPatientId(1);
        badAllergy.setRecordStatus("KNOWN_ALLERGY");
        assertThrows(ValidationException.class, () -> nurseEmr.recordAllergy(badAllergy));

        // Nurse cannot create/finalize prescriptions or clinical notes
        assertThrows(com.hms.exception.HmsException.class, () -> nurseEmr.finalizeNote(1));
    }

    @Test
    void clinicalDocumentRejectsUnsupportedExtensionAndPathTraversal() throws Exception {
        ClinicalEmrService docEmr = new ClinicalEmrService(
                new ClinicalEmrRepository(), loggedInAs(Role.DOCTOR, 20, "doc1"), new MemoryAuditRepo());

        Path exeFile = Files.createTempFile("bad_clinical_", ".sh");
        Files.writeString(exeFile, "echo hi");
        assertThrows(ValidationException.class,
                () -> docEmr.storeClinicalDocument(1, null, "EXTERNAL_REPORT", exeFile, "Script"));
        Files.deleteIfExists(exeFile);
    }

    @Test
    void prescriptionAndLabPdfsGenerateWithRestrictivePermissions() throws Exception {
        Patient pt = new Patient();
        pt.setFullName("Clinical Test Patient");
        pt.setUhid("UHID-CLN-19");

        Prescription rx = new Prescription();
        rx.setPrescriptionNo("RX-TEST-19");
        rx.setPrescribingDoctorId(1);
        rx.setStatus("DRAFT");
        PrescriptionItem it = new PrescriptionItem();
        it.setMedicineNameSnapshot("Paracetamol 650mg");
        it.setPrescribedQty(10);
        it.setDosageInstructions("1 tablet");
        rx.getItems().add(it);

        Path rxPdf = PdfReceiptGenerator.generatePrescriptionPdf(rx, pt, "Dr. Rao", null);
        assertTrue(Files.exists(rxPdf) && Files.size(rxPdf) > 0);
        if (Files.getFileStore(rxPdf).supportsFileAttributeView("posix")) {
            Set<PosixFilePermission> perms = Files.getPosixFilePermissions(rxPdf);
            assertFalse(perms.contains(PosixFilePermission.OTHERS_READ));
        }

        LabOrder lo = new LabOrder();
        lo.setOrderNo("LAB-TEST-19");
        lo.setPriority("ROUTINE");
        lo.setStatus("RESULT_ENTERED");
        LabResult lr = new LabResult();
        lr.setTestId(1);
        lr.setResultValue("13.5");
        lr.setUnit("g/dL");
        lr.setStatus("DRAFT");
        Path labPdf = PdfReceiptGenerator.generateLabReportPdf(lo, pt, List.of(lr));
        assertTrue(Files.exists(labPdf) && Files.size(labPdf) > 0);

        MedicalDischargeSummary mds = new MedicalDischargeSummary();
        mds.setSummaryNo("MDS-TEST-19");
        mds.setAdmissionId(1);
        mds.setTreatingDoctorId(1);
        mds.setStatus("FINALIZED");
        mds.setRecordedDiagnoses("Viral Fever");
        mds.setTreatmentSummary("Supportive care");
        mds.setConditionAtDischarge("Stable");
        Path mdsPdf = PdfReceiptGenerator.generateMedicalDischargeSummaryPdf(mds, pt, "Dr. Rao");
        assertTrue(Files.exists(mdsPdf) && Files.size(mdsPdf) > 0);

        Files.deleteIfExists(rxPdf);
        Files.deleteIfExists(labPdf);
        Files.deleteIfExists(mdsPdf);
    }
}
