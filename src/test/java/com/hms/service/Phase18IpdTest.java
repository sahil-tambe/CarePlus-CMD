package com.hms.service;

import com.hms.exception.ValidationException;
import com.hms.model.*;
import com.hms.repository.AuditRepository;
import com.hms.repository.IpdRepository;
import com.hms.repository.UserRepository;
import com.hms.repository.WardRoomBedRepository;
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
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

class Phase18IpdTest {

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
    void rbacEnforcesClinicalVsAdministrativeDischargeAndWardPermissions() {
        assertTrue(RolePermissionPolicy.hasPermission(Role.ADMIN, Permission.MANAGE_WARDS_ROOMS_BEDS));
        assertTrue(RolePermissionPolicy.hasPermission(Role.ADMIN, Permission.AUTHORIZE_CLINICAL_DISCHARGE));

        assertTrue(RolePermissionPolicy.hasPermission(Role.DOCTOR, Permission.VIEW_INPATIENT));
        assertTrue(RolePermissionPolicy.hasPermission(Role.DOCTOR, Permission.AUTHORIZE_CLINICAL_DISCHARGE));
        assertFalse(RolePermissionPolicy.hasPermission(Role.DOCTOR, Permission.PROCESS_ADMIN_DISCHARGE));
        assertFalse(RolePermissionPolicy.hasPermission(Role.DOCTOR, Permission.MANAGE_WARDS_ROOMS_BEDS));

        assertTrue(RolePermissionPolicy.hasPermission(Role.BILLING, Permission.VIEW_IPD_FINANCIALS));
        assertTrue(RolePermissionPolicy.hasPermission(Role.BILLING, Permission.PROCESS_ADMIN_DISCHARGE));
        assertFalse(RolePermissionPolicy.hasPermission(Role.BILLING, Permission.AUTHORIZE_CLINICAL_DISCHARGE));

        assertTrue(RolePermissionPolicy.hasPermission(Role.RECEPTION, Permission.RESERVE_BED));
        assertTrue(RolePermissionPolicy.hasPermission(Role.RECEPTION, Permission.TRANSFER_PATIENT));
        assertFalse(RolePermissionPolicy.hasPermission(Role.RECEPTION, Permission.AUTHORIZE_CLINICAL_DISCHARGE));

        assertTrue(RolePermissionPolicy.hasPermission(Role.PHARMACIST, Permission.POST_IPD_CHARGES));
        assertFalse(RolePermissionPolicy.hasPermission(Role.PHARMACIST, Permission.AUTHORIZE_CLINICAL_DISCHARGE));
    }

    @Test
    void wardRoomBedValidationRejectsInvalidInputs() {
        WardRoomBedService svc = new WardRoomBedService(
                new WardRoomBedRepository(), loggedInAs(Role.ADMIN, 1, "admin1"), new MemoryAuditRepo());

        Ward badWard = new Ward();
        badWard.setWardName("ICU");
        assertThrows(ValidationException.class, () -> svc.createWard(badWard));

        Room badRoom = new Room();
        badRoom.setWardId(1);
        badRoom.setRoomNumber("R1");
        badRoom.setCapacity(0);
        assertThrows(ValidationException.class, () -> svc.createRoom(badRoom));

        Bed badBed = new Bed();
        badBed.setBedNumber("B1");
        badBed.setDailyRate(new BigDecimal("-50.00"));
        assertThrows(ValidationException.class, () -> svc.registerBed(badBed));

        WardRoomBedService recSvc = new WardRoomBedService(
                new WardRoomBedRepository(), loggedInAs(Role.RECEPTION, 2, "rec1"), new MemoryAuditRepo());
        assertThrows(ValidationException.class, () -> recSvc.reserveBed(1, 1, 0, "Invalid hours"));
        assertThrows(com.hms.exception.HmsException.class, () -> recSvc.createWard(badWard));
    }

    @Test
    void ipdServiceEnforcesRoleSeparationAndInputValidation() {
        IpdService billingIpd = new IpdService(
                new IpdRepository(), new BillingService(),
                loggedInAs(Role.BILLING, 3, "bill1"), new MemoryAuditRepo());

        // Billing cannot authorize clinical discharge
        assertThrows(com.hms.exception.HmsException.class, () -> billingIpd.authorizeClinicalDischarge(1));

        // Invalid advance / charge validation
        IpdAdvance badAdv = new IpdAdvance();
        badAdv.setAdmissionId(1);
        badAdv.setAmount(BigDecimal.ZERO);
        badAdv.setPaymentMode(PaymentMode.CASH);
        assertThrows(ValidationException.class, () -> billingIpd.collectAdvance(badAdv));

        IpdCharge badCharge = new IpdCharge();
        badCharge.setAdmissionId(1);
        badCharge.setQuantity(0);
        assertThrows(ValidationException.class, () -> billingIpd.postIpdCharge(badCharge, false));
    }

    @Test
    void administrativeDischargePdfGeneratesWithRestrictivePermissions() throws Exception {
        Patient pt = new Patient();
        pt.setFullName("Inpatient Test");
        pt.setUhid("UHID-IPD-18");

        IpdAdmission adm = new IpdAdmission();
        adm.setAdmissionId(99);
        adm.setAdmissionNo("ADM-TEST-99");
        adm.setDoctorId(1);
        adm.setAdmittedAt(LocalDateTime.now().minusDays(2));
        adm.setDischargedAt(LocalDateTime.now());
        adm.setStatus("DISCHARGED");
        adm.setFinalInvoiceId(101);

        BedOccupancyRecord rec = new BedOccupancyRecord();
        rec.setBedId(1);
        rec.setDailyRateSnapshot(new BigDecimal("1200.00"));
        rec.setStartedAt(OffsetDateTime.now(ZoneOffset.UTC).minusDays(2));
        rec.setEndedAt(OffsetDateTime.now(ZoneOffset.UTC));

        Path pdf = PdfReceiptGenerator.generateDischargeDocumentPdf(
                adm, pt, "Dr. Sharma", List.of(rec), "DIS-TEST-18", "Reception Staff");
        assertTrue(Files.exists(pdf) && Files.size(pdf) > 0);
        if (Files.getFileStore(pdf).supportsFileAttributeView("posix")) {
            Set<PosixFilePermission> perms = Files.getPosixFilePermissions(pdf);
            assertFalse(perms.contains(PosixFilePermission.OTHERS_READ));
            assertFalse(perms.contains(PosixFilePermission.GROUP_READ));
        }
        Files.deleteIfExists(pdf);
    }
}
