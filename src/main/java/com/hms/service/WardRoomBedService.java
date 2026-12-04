package com.hms.service;

import com.hms.exception.ValidationException;
import com.hms.model.*;
import com.hms.repository.AuditRepository;
import com.hms.repository.WardRoomBedRepository;
import com.hms.security.Permission;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;

public class WardRoomBedService {

    private final WardRoomBedRepository repository;
    private final AuthService authService;
    private final AuditRepository auditRepository;

    public WardRoomBedService(
            WardRoomBedRepository repository,
            AuthService authService,
            AuditRepository auditRepository) {
        this.repository = repository;
        this.authService = authService;
        this.auditRepository = auditRepository;
    }

    public Ward createWard(Ward w) {
        User actor = requirePermissionIfConfigured(Permission.MANAGE_WARDS_ROOMS_BEDS);
        if (w == null || w.getWardCode() == null || w.getWardCode().isBlank()) {
            throw new ValidationException("Ward code is required.");
        }
        if (w.getWardName() == null || w.getWardName().isBlank()) {
            throw new ValidationException("Ward name is required.");
        }
        if (w.getWardCategory() == null || w.getWardCategory().isBlank()) {
            throw new ValidationException("Ward category is required.");
        }
        w.setBranchId(actor == null ? 1 : actor.getBranchId());
        return repository.createWard(w, actor, auditRepository);
    }

    public Ward updateWard(Ward w) {
        User actor = requirePermissionIfConfigured(Permission.MANAGE_WARDS_ROOMS_BEDS);
        if (w == null || w.getWardId() <= 0) throw new ValidationException("Valid ward ID is required.");
        w.setBranchId(actor == null ? 1 : actor.getBranchId());
        return repository.updateWard(w, actor, auditRepository);
    }

    public List<Ward> getWards(boolean includeInactive) {
        User actor = requirePermissionIfConfigured(Permission.VIEW_INPATIENT);
        return repository.findWards(actor == null ? 1 : actor.getBranchId(), includeInactive);
    }

    public Room createRoom(Room r) {
        User actor = requirePermissionIfConfigured(Permission.MANAGE_WARDS_ROOMS_BEDS);
        if (r == null || r.getWardId() <= 0) throw new ValidationException("Valid ward ID is required.");
        if (r.getRoomNumber() == null || r.getRoomNumber().isBlank()) throw new ValidationException("Room number is required.");
        if (r.getCapacity() <= 0) throw new ValidationException("Room capacity must be positive.");
        if (r.getStandardCharge() == null || r.getStandardCharge().signum() < 0) {
            throw new ValidationException("Room standard charge cannot be negative.");
        }
        r.setBranchId(actor == null ? 1 : actor.getBranchId());
        r.setStandardCharge(BillingRules.money(r.getStandardCharge()));
        return repository.createRoom(r, actor, auditRepository);
    }

    public List<Room> getRoomsByWard(Integer wardId) {
        User actor = requirePermissionIfConfigured(Permission.VIEW_INPATIENT);
        return repository.findRoomsByWard(actor == null ? 1 : actor.getBranchId(), wardId);
    }

    public Bed registerBed(Bed b) {
        User actor = requirePermissionIfConfigured(Permission.MANAGE_WARDS_ROOMS_BEDS);
        if (b == null || b.getBedNumber() == null || b.getBedNumber().isBlank()) {
            throw new ValidationException("Bed number is required.");
        }
        if (b.getDailyRate() == null || b.getDailyRate().signum() < 0) {
            throw new ValidationException("Bed daily rate cannot be negative.");
        }
        b.setBranchId(actor == null ? 1 : actor.getBranchId());
        b.setDailyRate(BillingRules.money(b.getDailyRate()));
        return repository.registerBed(b, actor, auditRepository);
    }

    public Bed updateBedOperationalState(
            int bedId, BigDecimal newRate, BedStatus newStatus, Boolean active, boolean cleaningConfirmed) {
        User actor = requirePermissionIfConfigured(Permission.MANAGE_WARDS_ROOMS_BEDS);
        if (newRate != null && newRate.signum() < 0) {
            throw new ValidationException("Bed daily rate cannot be negative.");
        }
        return repository.updateBedOperationalState(
                actor == null ? 1 : actor.getBranchId(),
                bedId,
                newRate == null ? null : BillingRules.money(newRate),
                newStatus,
                active,
                cleaningConfirmed,
                actor,
                auditRepository);
    }

    public BedReservation reserveBed(int bedId, int patientId, int hoursValid, String notes) {
        User actor = requirePermissionIfConfigured(Permission.RESERVE_BED);
        if (hoursValid <= 0 || hoursValid > 168) {
            throw new ValidationException("Reservation duration must be between 1 and 168 hours.");
        }
        OffsetDateTime expiresAt = OffsetDateTime.now().plusHours(hoursValid);
        return repository.reserveBed(
                actor == null ? 1 : actor.getBranchId(), bedId, patientId, expiresAt, notes, actor, auditRepository);
    }

    public int releaseExpiredReservations() {
        User actor = requirePermissionIfConfigured(Permission.VIEW_INPATIENT);
        return repository.releaseExpiredReservations(actor == null ? 1 : actor.getBranchId(), auditRepository);
    }

    public List<Bed> getBeds(boolean onlyAvailable) {
        User actor = requirePermissionIfConfigured(Permission.VIEW_INPATIENT);
        return repository.findAllBeds(actor == null ? 1 : actor.getBranchId(), onlyAvailable);
    }

    private User requirePermissionIfConfigured(Permission permission) {
        if (authService == null) return null;
        authService.requirePermission(permission);
        return authService.getCurrentUser();
    }
}
