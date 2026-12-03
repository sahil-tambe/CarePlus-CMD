package com.hms.service;

import com.hms.exception.ValidationException;
import com.hms.repository.UserRepository;
import com.hms.repository.StaffRepository;
import com.hms.model.Role;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class StaffManagementServiceTest {

    private final AuthService authService =
            new AuthService(new UserRepository());

    private final StaffManagementService service =
            new StaffManagementService(
                    new StaffRepository(),
                    authService
            );

    @Test
    void unauthenticatedUserCannotViewStaff() {

        assertThrows(ValidationException.class,
                () -> service.getAllStaff());
    }

    @Test
    void unauthenticatedUserCannotSearchStaff() {

        assertThrows(ValidationException.class,
                () -> service.getStaffById(1));
    }

    @Test
    void unauthenticatedUserCannotRegisterStaff() {

        assertThrows(ValidationException.class,
                () -> service.registerStaff(
                        "test_staff",
                        "Test Employee",
                        Role.RECEPTION,
                        "BlueRiver!2026",
                        "BlueRiver!2026"));
    }

    @Test
    void unauthenticatedUserCannotUpdateName() {

        assertThrows(ValidationException.class,
                () -> service.updateFullName(
                        1, "Updated Employee"));
    }

    @Test
    void unauthenticatedUserCannotChangeRole() {

        assertThrows(ValidationException.class,
                () -> service.changeRole(
                        1, Role.BILLING));
    }

    @Test
    void unauthenticatedUserCannotActivateStaff() {

        assertThrows(ValidationException.class,
                () -> service.activateStaff(1));
    }

    @Test
    void unauthenticatedUserCannotDeactivateStaff() {

        assertThrows(ValidationException.class,
                () -> service.deactivateStaff(1));
    }

    @Test
    void unauthenticatedUserCannotResetPassword() {

        assertThrows(ValidationException.class,
                () -> service.resetStaffPassword(
                        1,
                        "BlueRiver!2026",
                        "BlueRiver!2026"));
    }

    @Test
    void nullRepositoryRejected() {

        assertThrows(NullPointerException.class,
                () -> new StaffManagementService(
                        null, authService));
    }

    @Test
    void nullAuthServiceRejected() {

        assertThrows(NullPointerException.class,
                () -> new StaffManagementService(
                        new StaffRepository(), null));
    }
}
