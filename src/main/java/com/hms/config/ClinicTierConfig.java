package com.hms.config;

import com.hms.exception.ValidationException;

public final class ClinicTierConfig {
    public static final int STARTER_MAX_PATIENTS = 50;

    private ClinicTierConfig() {}

    public static String getActivePlan() {
        String plan = DatabaseConfig.getProperty("clinic.plan");
        return (plan == null || plan.isBlank()) ? "STARTER" : plan.trim().toUpperCase();
    }

    public static void validatePatientRegistrationAllowed(int currentPatientCount) {
        String plan = getActivePlan();
        if ("STARTER".equals(plan) && currentPatientCount >= STARTER_MAX_PATIENTS) {
            throw new ValidationException(
                    "STARTER plan limit (" + STARTER_MAX_PATIENTS + " patients) reached. "
                            + "Upgrade to CLINIC_PRO or MULTI_CLINIC in application.properties for unlimited patients."
            );
        }
    }
}
