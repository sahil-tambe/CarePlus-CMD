package com.hms.service;

import com.hms.exception.ValidationException;
import com.hms.model.CashierShift;
import com.hms.model.Role;
import com.hms.model.User;
import com.hms.repository.AuditRepository;
import com.hms.repository.CashierShiftRepository;
import com.hms.security.Permission;

import java.math.BigDecimal;
import java.util.Map;
import java.util.Optional;

public class CashierShiftService {

    private final CashierShiftRepository shiftRepository;
    private final AuthService authService;
    private final AuditRepository auditRepository;

    public CashierShiftService(
            CashierShiftRepository shiftRepository,
            AuthService authService,
            AuditRepository auditRepository) {
        this.shiftRepository = shiftRepository;
        this.authService = authService;
        this.auditRepository = auditRepository;
    }

    public CashierShift openShift(BigDecimal openingCash) {
        User actor = requirePermissionIfConfigured(Permission.MANAGE_CASHIER_SHIFTS);
        BigDecimal safeOpening = BillingRules.money(openingCash);
        int branchId = actor == null ? 1 : actor.getBranchId();
        return shiftRepository.openShift(branchId, actor, safeOpening, auditRepository);
    }

    public Optional<CashierShift> getMyOpenShift() {
        User actor = requirePermissionIfConfigured(Permission.MANAGE_CASHIER_SHIFTS);
        int branchId = actor == null ? 1 : actor.getBranchId();
        return shiftRepository.findOpenShift(branchId, actor.getUserId());
    }

    public Map<String, BigDecimal> getShiftPaymentBreakdown(int shiftId) {
        User actor = requirePermissionIfConfigured(Permission.MANAGE_CASHIER_SHIFTS);
        int branchId = actor == null ? 1 : actor.getBranchId();
        CashierShift shift = shiftRepository.findById(branchId, shiftId)
                .orElseThrow(() -> new ValidationException("Cashier shift not found."));
        if (actor != null && actor.getRole() != Role.ADMIN && shift.getCashierUserId() != actor.getUserId()) {
            throw new ValidationException("You may only view your own cashier shift.");
        }
        return shiftRepository.summarizeShiftPayments(shiftId);
    }

    public CashierShift closeMyShift(BigDecimal actualCash, String notes) {
        User actor = requirePermissionIfConfigured(Permission.MANAGE_CASHIER_SHIFTS);
        BigDecimal safeActual = BillingRules.money(actualCash);
        int branchId = actor == null ? 1 : actor.getBranchId();
        CashierShift open = shiftRepository.findOpenShift(branchId, actor.getUserId())
                .orElseThrow(() -> new ValidationException("No open cashier shift found."));
        return shiftRepository.closeShift(branchId, open.getShiftId(), actor, safeActual, notes, auditRepository);
    }

    private User requirePermissionIfConfigured(Permission permission) {
        if (authService == null) {
            return null;
        }
        authService.requirePermission(permission);
        return authService.getCurrentUser();
    }
}
