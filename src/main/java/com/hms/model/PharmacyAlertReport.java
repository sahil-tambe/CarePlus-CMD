package com.hms.model;

import java.util.List;

public record PharmacyAlertReport(
        List<Medicine> outOfStock,
        List<Medicine> lowStock,
        List<MedicineBatch> expiredBatches,
        List<MedicineBatch> expiringWithin7Days,
        List<MedicineBatch> expiringWithin30Days,
        List<MedicineBatch> expiringWithin60Days,
        List<MedicineBatch> expiringWithin90Days,
        List<MedicineBatch> quarantinedOrRecalled,
        List<Medicine> slowMovingMedicines
) {
}
