package com.hms.ui;

import com.hms.config.ClinicTierConfig;
import com.hms.config.DatabaseConfig;
import com.hms.exception.DatabaseException;
import com.hms.exception.HmsException;
import com.hms.exception.ResourceNotFoundException;
import com.hms.exception.ValidationException;
import com.hms.model.*;
import com.hms.repository.*;
import com.hms.service.*;
import com.hms.util.CsvExporter;
import com.hms.util.PdfReceiptGenerator;
import com.hms.util.WhatsAppShareUtil;
import com.hms.security.Permission;
import com.hms.security.MenuAction;
import com.hms.model.AuditAction;
import com.hms.model.AuditOutcome;
import com.hms.model.StaffSummary;
import com.hms.repository.AuditRepository;
import com.hms.repository.StaffRepository;
import com.hms.service.AuditService;
import com.hms.service.StaffManagementService;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeParseException;
import java.util.*;

public class ConsoleMenu {
    private final Scanner scanner = new Scanner(System.in);
    private final UserRepository userRepository = new UserRepository();
    private final PatientRepository patientRepository = new PatientRepository();
    private final DoctorRepository doctorRepository = new DoctorRepository();
    private final AppointmentRepository appointmentRepository = new AppointmentRepository();
    private final IpdRepository ipdRepository = new IpdRepository();
    private final AuditRepository auditRepository = new AuditRepository();
    private final DepartmentRepository departmentRepository = new DepartmentRepository();
    private final StaffRepository staffRepository = new StaffRepository();
    private final DoctorScheduleRepository doctorScheduleRepository = new DoctorScheduleRepository();
    private final ServiceCatalogRepository serviceCatalogRepository = new ServiceCatalogRepository();
    private final CashierShiftRepository cashierShiftRepository = new CashierShiftRepository();
    private final InvoiceRepository invoiceRepository = new InvoiceRepository();
    private final FinancialApprovalRepository financialApprovalRepository = new FinancialApprovalRepository();
    private final PharmacyCatalogRepository pharmacyCatalogRepository = new PharmacyCatalogRepository();
    private final ProcurementRepository procurementRepository = new ProcurementRepository();
    private final PharmacyInventoryRepository pharmacyInventoryRepository = new PharmacyInventoryRepository();
    private final OutstandingPaymentService outstandingPaymentService = new OutstandingPaymentService();

    private final AuthService authService = new AuthService(userRepository);
    private final AuditService auditService =
            new AuditService(auditRepository);
    private final FinancialApprovalService financialApprovalService =
            new FinancialApprovalService(financialApprovalRepository, invoiceRepository, authService, auditRepository);
    private final PharmacyCatalogService pharmacyCatalogService =
            new PharmacyCatalogService(pharmacyCatalogRepository, authService, auditRepository);
    private final ProcurementService procurementService =
            new ProcurementService(procurementRepository, authService, auditRepository);
    private final PharmacyInventoryService pharmacyInventoryService =
            new PharmacyInventoryService(pharmacyInventoryRepository, authService, auditRepository);
    private final PatientService patientService =
            new PatientService(patientRepository, authService, auditService);
    private final DepartmentService departmentService =
            new DepartmentService(departmentRepository, authService, auditRepository);
    private final DoctorService doctorService =
            new DoctorService(doctorRepository, departmentRepository, staffRepository, authService, auditRepository);
    private final DoctorScheduleService doctorScheduleService =
            new DoctorScheduleService(doctorScheduleRepository, doctorRepository, appointmentRepository, authService, auditRepository);
    private final ServiceCatalogService serviceCatalogService =
            new ServiceCatalogService(serviceCatalogRepository, authService, auditRepository);
    private final CashierShiftService cashierShiftService =
            new CashierShiftService(cashierShiftRepository, authService, auditRepository);
    private final AppointmentService appointmentService = new AppointmentService(appointmentRepository,
            doctorRepository, doctorScheduleService);
    private final BillingService billingService = new BillingService();
    private final IpdService ipdService = new IpdService(ipdRepository, billingService);
    private final AutomationScheduler scheduler = new AutomationScheduler();

    private static class CancelOperationException extends RuntimeException {
    }

    public void start() {
        scheduler.start();
        printBanner();

        while (true) {
            try {
                System.out.println("\n" + "=".repeat(64));
                System.out.println("  CAREPLUS HOSPITAL MANAGEMENT SYSTEM - SECURE LOGIN");
                System.out.println("=".repeat(64));
                if (Boolean.parseBoolean(DatabaseConfig.getProperty("clinic.demo"))) System.out.println("DEMO MODE: synthetic data only.");
                System.out.println("-".repeat(64));

                System.out.print("Username (or type 'exit' to quit): ");
                if (!scanner.hasNextLine()) break;
                String username = scanner.nextLine().trim();
                if ("exit".equalsIgnoreCase(username) || "quit".equalsIgnoreCase(username) || "q".equalsIgnoreCase(username)) {
                    break;
                }
                if (username.isEmpty()) {
                    continue;
                }

                String password = readSecurePassword();

                User loggedIn = authService.login(username, password);
                printSuccess("Authentication successful! Welcome, " + loggedIn.getFullName() + " [" + loggedIn.getRole() + "]");
                runRoleMenu(loggedIn);
                authService.logout();
                printInfo("You have been logged out securely.");
            } catch (HmsException e) {
                printError("Login failed: " + e.getMessage());
            } catch (java.util.NoSuchElementException eof) {
                break;
            } catch (Exception ex) {
                printError("Unexpected login error. Check configuration.");
            }
        }

        scheduler.stop();
        DatabaseConfig.shutdown();
        System.out.println("\nThank you for using CarePlus HMS. Goodbye!");
    }

    private void runRoleMenu(User user) {

        if (user.isMustChangePassword()) {

            System.out.println(
                    "\n[SECURITY] You are using a temporary password."
            );

            System.out.println(
                    "You must change your password before continuing."
            );
        }

    while (true) {

        try {

            authService.getCurrentUser();

        } catch (ValidationException e) {

            System.out.println(
                    "[SECURITY] " + e.getMessage()
            );

            authService.logout();

            return;
        }

        System.out.println("\n" + "=".repeat(64));

        System.out.printf(
                "  MAIN MENU | User: %s | Role: %s%n",
                user.getFullName(),
                user.getRole()
        );

        System.out.println("=".repeat(64));

        // Display only authorized options
        for (MenuAction action : MenuAction.values()) {

            if (authService.hasPermission(
                    action.getPermission())) {

                System.out.printf(
                        " [%2d] %s%n",
                        action.getOption(),
                        action.getLabel(user.getRole())
                );
            }
        }

        System.out.println("  [0] Logout to Login Screen");
        System.out.println("-".repeat(64));
        System.out.print("Enter your choice: ");

        if (!scanner.hasNextLine()) {
            return;
        }

        String choice = scanner.nextLine().trim();

        try {

            if ("0".equals(choice)
                    || "logout".equalsIgnoreCase(choice)
                    || "exit".equalsIgnoreCase(choice)) {
                return;
            }

            // Find the requested menu action
            MenuAction action = MenuAction
                    .fromChoice(choice)
                    .orElseThrow(() ->
                            new ValidationException(
                                    "Invalid menu option: " + choice
                            )
                    );

            // Block unauthorized access
            authService.requirePermission(
                    action.getPermission()
            );

            // Execute the authorized operation
            switch (choice) {

                case "1" -> handleRegisterPatient(user);

                case "2" -> handleSearchPatients();

                case "3" -> handleBookAppointment(user);

                case "4" -> handleViewQueue(user);

                case "5" -> handleUpdateAppointmentStatus(user);

                case "6" -> handleBilling(user);

                case "7" -> handleIpdAdmission(user);

                case "8" -> handleIpdDischarge(user);

                case "9" -> handleHospitalAnalytics(user);

                case "10" -> handleExportPatientsCsv();

                case "11" -> handlePharmacyAlertsAndBackup(user);

                case "12" -> handleOutstandingPayment(user);

                case "13" -> handleInvoiceLookup();

                case "14" -> handleMedicineCatalog();

                case "15" -> {

                    handleChangePassword();

                    if (!authService.hasPermission(
                            Permission.CHANGE_PASSWORD)) {

                        return;
                    }
                }

                case "16" -> handleStaffManagement();

                case "17" -> handleViewAuditLogs();

                case "18" -> handlePatientManagement(user);

                case "19" -> handleDoctorAndDepartmentManagement(user);

                case "20" -> handleDoctorDashboard(user);

                case "21" -> handleBillingManagement(user);

                case "22" -> handleFinancialApprovalsMenu(user);

                case "23" -> handlePharmacyManagementMenu(user);

                default -> printWarning(
                        "Invalid menu option."
                );
            }

        } catch (CancelOperationException ce) {

            printInfo(
                    "Operation cancelled by user. Returning to main menu."
            );

        } catch (ValidationException ve) {

            printWarning(
                    "Validation Error: " + ve.getMessage()
            );

        } catch (ResourceNotFoundException re) {

            printWarning(
                    "Not Found: " + re.getMessage()
            );

        } catch (HmsException e) {

            printError(
                    "Action Failed: " + e.getMessage()
            );

        } catch (java.util.NoSuchElementException eof) {

            return;

        } catch (Exception ex) {

            printError(
                    "Unexpected operation error. Contact administrator."
            );
        }
    }
}

    // =========================================================================
    // 1. PATIENT REGISTRATION
    // =========================================================================
    private void handleRegisterPatient(User user) {
        authService.requirePermission(Permission.REGISTER_PATIENT);
        ClinicTierConfig.validatePatientRegistrationAllowed(patientRepository.countTotalPatients());

        System.out.println("\n" + "-".repeat(50));
        System.out.println("  PATIENT REGISTRATION (Type 'cancel' to abort)");
        System.out.println("-".repeat(50));

        String fullName = promptNonEmptyString("Patient Full Name: ");
        String phone = promptIndianPhone("10-Digit Mobile Number: ");

        System.out.print("Date of Birth (YYYY-MM-DD, optional - press Enter to enter age): ");
        String dobInput = scanner.nextLine().trim();
        if ("cancel".equalsIgnoreCase(dobInput)) {
            throw new CancelOperationException();
        }
        java.time.LocalDate dob = null;
        int age = 0;
        if (!dobInput.isEmpty()) {
            try {
                dob = java.time.LocalDate.parse(dobInput);
            } catch (java.time.format.DateTimeParseException e) {
                throw new ValidationException("Invalid Date of Birth format. Use YYYY-MM-DD.");
            }
        } else {
            age = promptInt("Age (0-125): ", 0, 125);
        }

        Gender gender = promptGender();

        System.out.print("Alternate Mobile (10 digits, optional): ");
        String altPhone = scanner.nextLine().trim();

        System.out.print("Email Address (optional): ");
        String email = scanner.nextLine().trim();

        System.out.print("ABHA ID (14 digits, optional - press Enter to skip): ");
        String abha = scanner.nextLine().trim();

        System.out.print("Blood Group (optional, e.g. O+, A+, B+): ");
        String blood = scanner.nextLine().trim();

        System.out.print("Allergies / Chronic Conditions (optional): ");
        String allergies = scanner.nextLine().trim();

        System.out.print("Referral Source (e.g. Walk-in, Google, Doctor): ");
        String ref = scanner.nextLine().trim();
        if (ref.isEmpty()) ref = "Walk-in";

        System.out.print("Residential Address (optional): ");
        String address = scanner.nextLine().trim();

        System.out.print("City (optional): ");
        String city = scanner.nextLine().trim();

        System.out.print("State (optional): ");
        String state = scanner.nextLine().trim();

        System.out.print("PIN Code (6 digits, optional): ");
        String pinCode = scanner.nextLine().trim();

        System.out.print("Emergency Contact Name (optional): ");
        String ecName = scanner.nextLine().trim();

        System.out.print("Emergency Contact Mobile (10 digits, optional): ");
        String ecPhone = scanner.nextLine().trim();

        System.out.print("Emergency Contact Relationship (optional): ");
        String ecRelation = scanner.nextLine().trim();

        Patient p = new Patient();
        p.setFullName(fullName);
        p.setPhone(phone);
        p.setDateOfBirth(dob);
        p.setAge(age);
        p.setGender(gender);
        p.setAltPhone(altPhone.isEmpty() ? null : altPhone);
        p.setEmail(email.isEmpty() ? null : email);
        p.setAbhaId(abha.isEmpty() ? null : abha);
        p.setBloodGroup(blood.isEmpty() ? null : blood);
        p.setAllergies(allergies.isEmpty() ? null : allergies);
        p.setReferralSource(ref);
        p.setAddress(address.isEmpty() ? null : address);
        p.setCity(city.isEmpty() ? null : city);
        p.setState(state.isEmpty() ? null : state);
        p.setPinCode(pinCode.isEmpty() ? null : pinCode);
        p.setEmergencyContactName(ecName.isEmpty() ? null : ecName);
        p.setEmergencyContactPhone(ecPhone.isEmpty() ? null : ecPhone);
        p.setEmergencyContactRelation(ecRelation.isEmpty() ? null : ecRelation);

        List<Patient> potentialMatches = patientService.findPotentialDuplicates(p);
        if (!potentialMatches.isEmpty()) {
            printWarning("Potential matching patient record(s) found (shared mobile, name/DOB, or ABHA):");
            for (Patient match : potentialMatches) {
                System.out.printf("  ID=%d | UHID=%s | Name=%s | Age=%d | Phone=%s | Active=%s%n",
                        match.getPatientId(), match.getUhid(), match.getFullName(),
                        match.getAge(), match.getPhone(), match.isActive() ? "YES" : "NO");
            }
            System.out.print("Continue with registration? (yes/no): ");
            String confirm = scanner.nextLine().trim();
            if (!"yes".equalsIgnoreCase(confirm) && !"y".equalsIgnoreCase(confirm)) {
                printInfo("Registration cancelled.");
                return;
            }
        }

        try {
            Patient saved = patientService.registerPatient(p, false);
            printSuccess("Patient Registered Successfully!");
            System.out.printf("  UHID Assigned : %s%n", saved.getUhid());
            System.out.printf("  Patient Name  : %s%n", saved.getFullName());
            System.out.printf("  Phone Number  : %s%n", saved.getPhone());
        } catch (ValidationException dupEx) {
            if (dupEx.getMessage().contains("already exists")) {
                printWarning(dupEx.getMessage());
                System.out.print("Do you want to proceed with duplicate override? (yes/no): ");
                String ans = scanner.nextLine().trim();
                if ("yes".equalsIgnoreCase(ans) || "y".equalsIgnoreCase(ans)) {
                    Patient saved = patientService.registerPatient(p, true);
                    printSuccess("Patient registered with duplicate override. UHID: " + saved.getUhid());
                } else {
                    printInfo("Registration cancelled.");
                }
            } else {
                throw dupEx;
            }
        }
    }

    // =========================================================================
    // 2. PATIENT SEARCH
    // =========================================================================
    private void handleSearchPatients() {
        authService.requirePermission(Permission.SEARCH_PATIENT);
        System.out.println("\n" + "-".repeat(50));
        System.out.println("  SEARCH PATIENTS (Type 'cancel' to abort)");
        System.out.println("-".repeat(50));

        System.out.print("Enter search keyword (ID, UHID, Name, Phone, or ABHA): ");
        String kw = scanner.nextLine().trim();
        if ("cancel".equalsIgnoreCase(kw)) {
            throw new CancelOperationException();
        }

        int page = 0;
        int pageSize = 10;
        while (true) {
            List<Patient> list = patientService.searchPatients(kw, page, pageSize, true);
            if (list.isEmpty()) {
                if (page == 0) {
                    printWarning("No patients found matching keyword: '" + kw + "'.");
                } else {
                    printInfo("No more patient records.");
                }
                return;
            }

            System.out.printf("%nPage %d (showing %d record(s)):%n", page + 1, list.size());
            printPatientTable(list);
            if (list.size() < pageSize) {
                return;
            }
            System.out.print("View next page? (yes/no): ");
            if (!"yes".equalsIgnoreCase(scanner.nextLine().trim())) {
                return;
            }
            page++;
        }
    }

    // =========================================================================
    // 3. BOOK APPOINTMENT
    // =========================================================================
    private void handleBookAppointment(User user) {
        authService.requireRole(Role.ADMIN, Role.RECEPTION);

        System.out.println("\n" + "-".repeat(50));
        System.out.println("  OPD APPOINTMENT BOOKING (Type 'cancel' to abort)");
        System.out.println("-".repeat(50));

        String uhid = promptNonEmptyString("Patient UHID (e.g. HMS-2026-0001): ");
        Patient patient = patientService.findByUhid(uhid);
        System.out.println("  Selected Patient: " + patient.getFullName() + " (Age: " + patient.getAge() + ", Phone: " + patient.getPhone() + ")");

        List<Doctor> doctors = doctorRepository.findAllActive(user.getBranchId());
        if (doctors.isEmpty()) {
            printWarning("No active doctors registered for branch ID " + user.getBranchId());
            return;
        }

        List<Department> depts = departmentService.getDepartments(true);
        if (!depts.isEmpty()) {
            System.out.println("\nActive Departments (optional filter - press Enter for all):");
            for (Department d : depts) {
                System.out.printf("  [%d] %s (%s)%n", d.getDepartmentId(), d.getName(), d.getCode());
            }
            System.out.print("Filter by Department ID (or Enter for all): ");
            String deptIn = scanner.nextLine().trim();
            if (!deptIn.isEmpty()) {
                int filterDeptId = Integer.parseInt(deptIn);
                List<Doctor> filtered = doctors.stream()
                        .filter(doc -> Integer.valueOf(filterDeptId).equals(doc.getDepartmentId())
                                && doc.isAvailableForAppointments())
                        .toList();
                if (!filtered.isEmpty()) {
                    doctors = filtered;
                } else {
                    printWarning("No available doctors found in selected department; showing all active doctors.");
                }
            }
        }

        printDoctorsTable(doctors);
        int docId = promptDoctorId(doctors);

        LocalDate apptDate = promptDate("Appointment Date (YYYY-MM-DD, press Enter for Today): ", true);
        List<LocalTime> availableSlots = doctorScheduleService.getAvailableSlots(user.getBranchId(), docId, apptDate);
        if (!availableSlots.isEmpty()) {
            System.out.println("Available slots on " + apptDate + ": "
                    + availableSlots.stream().limit(16).map(LocalTime::toString).collect(java.util.stream.Collectors.joining(", "))
                    + (availableSlots.size() > 16 ? " ..." : ""));
        }
        LocalTime slotTime = promptTime("Slot Time within clinic hours 08:00 to 21:00 (HH:MM, e.g. 10:30): ");
        VisitType visitType = promptVisitType();

        System.out.print("Chief Complaint / Symptoms (optional): ");
        String complaint = scanner.nextLine().trim();
        if ("cancel".equalsIgnoreCase(complaint)) throw new CancelOperationException();

        Appointment appt = appointmentService.bookAppointment(
                user.getBranchId(), patient.getPatientId(), docId, apptDate, slotTime, visitType, complaint
        );

        BigDecimal fee = appointmentService.resolveDefaultConsultationFee(docId, visitType);
        printSuccess("Appointment Confirmed Successfully!");
        System.out.printf("  Token Number    : #%02d%n", appt.getTokenNo());
        System.out.printf("  Doctor ID       : %d%n", appt.getDoctorId());
        System.out.printf("  Date & Time     : %s at %s%n", appt.getAppointmentDate(), appt.getSlotTime());
        System.out.printf("  Visit Type      : %s%n", appt.getVisitType());
        System.out.printf("  Consultation Fee: INR %s%n", fee.toPlainString());
    }

    // =========================================================================
    // 4. VIEW TODAY'S QUEUE
    // =========================================================================
    private void handleViewQueue(User user) {
        LocalDate today = LocalDate.now();
        authService.requireRole(Role.ADMIN, Role.RECEPTION, Role.DOCTOR);
        List<Appointment> queue = user.getRole() == Role.DOCTOR
                ? appointmentService.getDoctorQueueForDate(user.getBranchId(), assignedDoctor(user), today)
                : appointmentService.getQueueForDate(user.getBranchId(), today);
        if (queue.isEmpty()) {
            printInfo("No appointments booked for today (" + today + ").");
            return;
        }

        printQueueTable(queue);
    }

    // =========================================================================
    // 5. UPDATE APPOINTMENT STATUS
    // =========================================================================
    private void handleUpdateAppointmentStatus(User user) {
        authService.requireRole(Role.ADMIN, Role.RECEPTION, Role.DOCTOR);

        System.out.println("\n" + "-".repeat(50));
        System.out.println("  UPDATE APPOINTMENT STATUS (Type 'cancel' to abort)");
        System.out.println("-".repeat(50));

        int apptId = promptInt("Enter Appointment ID to update: ", 1, 999999);
        Appointment appt = appointmentRepository.findById(apptId)
                .orElseThrow(() -> new ResourceNotFoundException("Appointment not found with ID: " + apptId));

        if (user.getRole() == Role.DOCTOR && appt.getDoctorId() != assignedDoctor(user)) throw new ValidationException("Not your appointment.");
        System.out.printf("Current Status: [%s] for Patient ID: %d, Doctor ID: %d, Time: %s%n",
                appt.getStatus(), appt.getPatientId(), appt.getDoctorId(), appt.getSlotTime());

        System.out.println("Select Target Status:");
        System.out.println("  1. CHECKED_IN");
        System.out.println("  2. IN_CONSULTATION");
        System.out.println("  3. COMPLETED");
        System.out.println("  4. CANCELLED");
        System.out.print("Choice: ");
        String stChoice = scanner.nextLine().trim();
        if ("cancel".equalsIgnoreCase(stChoice)) throw new CancelOperationException();

        AppointmentStatus target = switch (stChoice) {
            case "1", "CHECKED_IN" -> AppointmentStatus.CHECKED_IN;
            case "2", "IN_CONSULTATION" -> AppointmentStatus.IN_CONSULTATION;
            case "3", "COMPLETED" -> AppointmentStatus.COMPLETED;
            case "4", "CANCELLED" -> AppointmentStatus.CANCELLED;
            default -> throw new ValidationException("Invalid status option chosen.");
        };

        if (user.getRole() == Role.RECEPTION && target != AppointmentStatus.CHECKED_IN && target != AppointmentStatus.CANCELLED) throw new ValidationException("Reception can only check in or cancel.");
        appointmentService.updateStatus(apptId, target);
        printSuccess("Appointment #" + apptId + " transitioned from " + appt.getStatus() + " to " + target);
    }

    // =========================================================================
    // 6. BILLING & PAYMENTS
    // =========================================================================
    private void handleBilling(User user) {
        authService.requireRole(Role.ADMIN, Role.RECEPTION, Role.BILLING, Role.PHARMACIST);

        System.out.println("\n" + "-".repeat(50));
        System.out.println("  OPD / PHARMACY BILLING (Type 'cancel' to abort)");
        System.out.println("-".repeat(50));

        String uhid = promptNonEmptyString("Patient UHID: ");
        Patient patient = patientService.findByUhid(uhid);
        System.out.println("  Billing for: " + patient.getFullName() + " (UHID: " + patient.getUhid() + ")");

        List<InvoiceItem> items = new ArrayList<>();
        int itemIndex = 1;
        while (true) {
            System.out.println("\nLine Item #" + itemIndex + ":");
            System.out.println("  1. CONSULTATION");
            System.out.println("  2. PHARMACY");
            System.out.println("  3. LAB");
            System.out.println("  4. PROCEDURE");
            System.out.println("  5. BED_CHARGE");
            System.out.print("Select Item Type (1-5, or 'cancel'): ");
            String typeChoice = scanner.nextLine().trim();
            if ("cancel".equalsIgnoreCase(typeChoice)) throw new CancelOperationException();

            String itemType = switch (typeChoice) {
                case "1", "CONSULTATION" -> "CONSULTATION";
                case "2", "PHARMACY" -> "PHARMACY";
                case "3", "LAB" -> "LAB";
                case "4", "PROCEDURE" -> "PROCEDURE";
                case "5", "BED_CHARGE" -> "BED_CHARGE";
                default -> throw new ValidationException("Invalid item type selection.");
            };

            Integer medicineId = null;
            if (!"PHARMACY".equals(itemType)) {

    authService.requirePermission(
            Permission.NON_PHARMACY_BILLING
    );
}

            String desc;
            BigDecimal price;
            if (medicineId != null) {
                try (Connection c = DatabaseConfig.getConnection(); PreparedStatement ps = c.prepareStatement("SELECT name,unit_price,stock_qty FROM medicines WHERE medicine_id=? AND branch_id=1 AND expiry_date > CURRENT_DATE")) {
                    ps.setInt(1, medicineId);
                    try (ResultSet rs = ps.executeQuery()) {
                        if (!rs.next()) throw new ValidationException("Medicine not available or expired.");
                        desc = rs.getString(1); price = rs.getBigDecimal(2);
                        System.out.println(desc + " | INR " + price + " | stock " + rs.getInt(3));
                    }
                } catch (SQLException e) { throw new com.hms.exception.DatabaseException("Cannot load pharmacy catalog.",e); }
            } else { desc = promptNonEmptyString("Item Description: "); price = promptBigDecimal("Unit Price (INR): ", BigDecimal.ZERO); }
            int qty = promptInt("Quantity (positive integer): ", 1, 10000);

            InvoiceItem it = new InvoiceItem();
            it.setItemType(itemType);
            it.setMedicineId(medicineId);
            it.setDescription(desc);
            it.setQuantity(qty);
            it.setUnitPrice(price);
            items.add(it);

            System.out.print("Add another line item? (yes/no): ");
            String more = scanner.nextLine().trim();
            if (!"yes".equalsIgnoreCase(more) && !"y".equalsIgnoreCase(more)) {
                break;
            }
            itemIndex++;
        }

        BigDecimal discount = BigDecimal.ZERO;
        BigDecimal waived = BigDecimal.ZERO;
        printInfo("Note: Discounts and waivers must be requested and approved via [22] Refunds, Discounts & Approvals.");
        BigDecimal paidNow = promptBigDecimal("Payment Received Now (INR, 0 for unpaid): ", BigDecimal.ZERO);

        PaymentMode mode = null;
        String refNo = null;
        if (paidNow.compareTo(BigDecimal.ZERO) > 0) {
            mode = promptPaymentMode();
            if (mode == PaymentMode.UPI) {
                refNo = promptNonEmptyString("UPI Transaction UTR / Ref ID (confirm in bank/merchant app first): ");
            } else {
                System.out.print("Payment Reference / Receipt Note (optional): ");
                refNo = scanner.nextLine().trim();
                if (refNo.isEmpty()) refNo = mode.name() + "-PAYMENT";
            }
        }

        Invoice invoice = billingService.createInvoiceAndRecordPayment(
                user.getBranchId(), patient.getPatientId(), null, null,
                items, discount, waived, paidNow, mode, refNo, user.getUserId()
        );

        Path pdfPath = null;
        String waUrl = null;
        try {
            pdfPath = PdfReceiptGenerator.generateReceiptPdf(invoice, patient);
            // Sharing disabled until a consent and delivery workflow exists.
        } catch (Exception pdfEx) {
            printWarning("Invoice committed to database, but PDF generation failed: " + pdfEx.getMessage());
        }

        printSuccess("Invoice Created and Committed Successfully!");
        printInvoiceSummary(invoice, pdfPath, waUrl);
    }

    // =========================================================================
    // 7. IPD ADMISSION
    // =========================================================================
    private void handleIpdAdmission(User user) {
        authService.requireRole(Role.ADMIN, Role.RECEPTION, Role.DOCTOR);

        System.out.println("\n" + "-".repeat(50));
        System.out.println("  IPD INPATIENT ADMISSION (Type 'cancel' to abort)");
        System.out.println("-".repeat(50));

        String uhid = promptNonEmptyString("Patient UHID: ");
        Patient patient = patientService.findByUhid(uhid);
        System.out.println("  Admitting Patient: " + patient.getFullName() + " (UHID: " + patient.getUhid() + ")");

        List<Bed> availableBeds = ipdService.getAvailableBeds(user.getBranchId());
        if (availableBeds.isEmpty()) {
            printWarning("No beds are currently AVAILABLE in branch ID " + user.getBranchId());
            return;
        }

        printBedsTable(availableBeds);
        int bedId = promptInt("Select Available Bed ID: ", 1, 999999);
        if (availableBeds.stream().noneMatch(b -> b.getBedId() == bedId)) throw new ValidationException("Select a listed bed.");

        List<Doctor> doctors = doctorRepository.findAllActive(user.getBranchId());
        printDoctorsTable(doctors);
        int docId = promptDoctorId(doctors);

        if (user.getRole() == Role.DOCTOR && docId != assignedDoctor(user)) throw new ValidationException("Select your assigned doctor ID.");
        System.out.print("Admission Diagnosis & Clinical Notes: ");
        String notes = scanner.nextLine().trim();
        if ("cancel".equalsIgnoreCase(notes)) throw new CancelOperationException();

        IpdAdmission adm = ipdService.admitPatient(patient.getPatientId(), docId, bedId, notes);
        printSuccess("Patient Admitted Successfully to Inpatient Ward!");
        System.out.printf("  Admission ID    : #%d%n", adm.getAdmissionId());
        System.out.printf("  Patient Name    : %s%n", patient.getFullName());
        System.out.printf("  Bed Assigned    : Bed ID %d (Status: OCCUPIED)%n", adm.getBedId());
        System.out.printf("  Admitted At     : %s%n", adm.getAdmittedAt());
    }

    // =========================================================================
    // 8. IPD DISCHARGE & BILL FINALIZATION
    // =========================================================================
    private void handleIpdDischarge(User user) {
        authService.requireRole(Role.ADMIN, Role.BILLING, Role.RECEPTION);

        System.out.println("\n" + "-".repeat(50));
        System.out.println("  IPD DISCHARGE & BILLING (Type 'cancel' to abort)");
        System.out.println("-".repeat(50));

        List<IpdAdmission> active = ipdService.getActiveAdmissions();
        if (active.isEmpty()) {
            printInfo("No active inpatients are currently admitted.");
            return;
        }

        printActiveAdmissionsTable(active);
        int admId = promptInt("Enter Admission ID to discharge: ", 1, 999999);

        BigDecimal discount = user.getRole() == Role.ADMIN ? promptBigDecimal("Discharge Discount (INR, 0 for none): ", BigDecimal.ZERO) : BigDecimal.ZERO;
        BigDecimal waived = user.getRole() == Role.ADMIN ? promptBigDecimal("Waived Amount (INR, 0 for none): ", BigDecimal.ZERO) : BigDecimal.ZERO;
        BigDecimal paidNow = promptBigDecimal("Discharge Payment Received Now (INR, 0 for unpaid): ", BigDecimal.ZERO);

        PaymentMode mode = null;
        String refNo = null;
        if (paidNow.compareTo(BigDecimal.ZERO) > 0) {
            mode = promptPaymentMode();
            if (mode == PaymentMode.UPI) {
                refNo = promptNonEmptyString("UPI Transaction UTR / Ref ID (confirm in bank/merchant app first): ");
            } else {
                System.out.print("Payment Reference / Receipt Note (optional): ");
                refNo = scanner.nextLine().trim();
                if (refNo.isEmpty()) refNo = "IPD-DISCHARGE-" + mode.name();
            }
        }

        Invoice inv = ipdService.dischargeAndGenerateBill(
                user.getBranchId(), admId, List.of(), discount, waived, paidNow, mode, refNo, user.getUserId()
        );

        Patient patient = patientRepository.findById(inv.getPatientId())
                .orElse(null);

        Path pdfPath = null;
        if (patient != null) {
            try {
                pdfPath = PdfReceiptGenerator.generateReceiptPdf(inv, patient);
            } catch (Exception pdfEx) {
                printWarning("Discharge bill created, but PDF receipt failed: " + pdfEx.getMessage());
            }
        }

        printSuccess("Patient Discharged and Final IPD Bill Created Atomically!");
        printInvoiceSummary(inv, pdfPath, null);
    }

    // =========================================================================
    // 9. HOSPITAL ANALYTICS & METRICS
    // =========================================================================
    private void handleHospitalAnalytics(User user) {
        authService.requireRole(Role.ADMIN, Role.BILLING);
        System.out.println("\n" + "=".repeat(64));
        System.out.println("  CAREPLUS HOSPITAL - METRICS & ANALYTICS OVERVIEW");
        System.out.println("=".repeat(64));

        int totalPatients = patientRepository.countTotalPatients();
        int todayAppts = appointmentService.getQueueForDate(user.getBranchId(), LocalDate.now()).size();
        int activeAdmissions = ipdService.getActiveAdmissions().size();

        BigDecimal totalRevenue = BigDecimal.ZERO;
        BigDecimal cashRevenue = BigDecimal.ZERO;
        BigDecimal upiRevenue = BigDecimal.ZERO;
        BigDecimal cardRevenue = BigDecimal.ZERO;

        int totalBeds = 0;
        int availableBeds = 0;

        String revSql = "SELECT COALESCE(SUM(amount), 0) FROM payments p JOIN invoices i ON p.invoice_id=i.invoice_id WHERE i.branch_id=1";
        String modeSql = "SELECT payment_mode, COALESCE(SUM(amount), 0) FROM payments p JOIN invoices i ON p.invoice_id=i.invoice_id WHERE i.branch_id=1 GROUP BY payment_mode";
        String bedsSql = "SELECT status, COUNT(*) FROM beds WHERE branch_id = ? GROUP BY status";

        try (Connection conn = DatabaseConfig.getConnection()) {
            try (PreparedStatement ps = conn.prepareStatement(revSql);
                 ResultSet rs = ps.executeQuery()) {
                if (rs.next()) totalRevenue = rs.getBigDecimal(1);
            }

            try (PreparedStatement ps = conn.prepareStatement(modeSql);
                 ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    String m = rs.getString(1);
                    BigDecimal val = rs.getBigDecimal(2);
                    if ("CASH".equalsIgnoreCase(m)) cashRevenue = val;
                    else if ("UPI".equalsIgnoreCase(m)) upiRevenue = val;
                    else if ("CARD".equalsIgnoreCase(m)) cardRevenue = val;
                }
            }

            try (PreparedStatement ps = conn.prepareStatement(bedsSql)) {
                ps.setInt(1, user.getBranchId());
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        String st = rs.getString(1);
                        int cnt = rs.getInt(2);
                        totalBeds += cnt;
                        if ("AVAILABLE".equalsIgnoreCase(st)) availableBeds = cnt;
                    }
                }
            }
        } catch (SQLException e) {
            printError("Failed to fetch analytics: " + e.getMessage());
        }

        System.out.printf("  * Total Registered Patients   : %d%n", totalPatients);
        System.out.printf("  * Today's OPD Appointments    : %d%n", todayAppts);
        System.out.printf("  * Active Inpatient Admissions : %d%n", activeAdmissions);
        System.out.printf("  * Total IPD Beds Registered   : %d (Available: %d, Occupied: %d)%n",
                totalBeds, availableBeds, (totalBeds - availableBeds));
        System.out.println("-".repeat(64));
        System.out.printf("  * Total Collections to Date   : INR %s%n", totalRevenue.toPlainString());
        System.out.printf("      - Cash Payments           : INR %s%n", cashRevenue.toPlainString());
        System.out.printf("      - UPI Payments            : INR %s%n", upiRevenue.toPlainString());
        System.out.printf("      - Card Payments           : INR %s%n", cardRevenue.toPlainString());
        System.out.println("=".repeat(64));
    }

    // =========================================================================
    // 10. EXPORT PATIENTS TO CSV
    // =========================================================================
    private void handleExportPatientsCsv() {
        authService.requireRole(Role.ADMIN);
        if (!"yes".equalsIgnoreCase(promptNonEmptyString("Authorized patient export? Type yes: "))) return;
        List<Patient> all = patientRepository.findAllForExport();
        if (all.isEmpty()) {
            printWarning("No patient records exist to export.");
            return;
        }
        Path csv = CsvExporter.exportPatientsCsv(all, "patients-" + LocalDate.now() + ".csv");
        printSuccess("Exported " + all.size() + " patient records to CSV file:");
        System.out.println("  " + csv.toAbsolutePath());
    }

    // =========================================================================
    // 11. PHARMACY ALERTS & DATABASE BACKUP
    // =========================================================================
    private void handlePharmacyAlertsAndBackup(User user) {
        authService.requireRole(Role.ADMIN, Role.PHARMACIST);
        scheduler.runPharmacyAlerts();
        if (authService.hasPermission(
                Permission.DATABASE_BACKUP)) {

            boolean backupSuccess = scheduler.runDatabaseBackup();
            auditDatabaseBackup(
                    authService.getCurrentUser(),
                    backupSuccess ? AuditOutcome.SUCCESS : AuditOutcome.FAILURE
            );
            if (backupSuccess) {
                printSuccess("Database backup completed successfully. Check 'backups/' directory.");
            } else {
                printError("Database backup failed. Check terminal logs for details.");
            }
        } else {
            printInfo("Pharmacy expiry and stock check completed.");
        }
    }

    // =========================================================================
    // ASCII TABLE FORMATTERS
    // =========================================================================
    private void handleInvoiceLookup() {
        authService.requireRole(Role.ADMIN, Role.BILLING, Role.RECEPTION);
        InvoiceRepository repo = new InvoiceRepository();
        Patient patient = patientService.findByUhid(promptNonEmptyString("Patient UHID: "));
        for (Invoice i : repo.outstanding(patient.getPatientId())) System.out.println(i.getInvoiceNo() + " | Due INR " + i.getBalanceDue());
        if (!"yes".equalsIgnoreCase(promptNonEmptyString("Reprint an invoice? Type yes: "))) return;
        Invoice invoice = repo.findByNumber(promptNonEmptyString("Invoice number: "));
        if (invoice.getPatientId() != patient.getPatientId()) throw new ValidationException("Invoice does not belong to this patient.");
        printInvoiceSummary(invoice, PdfReceiptGenerator.generateReceiptPdf(invoice,patient), null);
    }

    private void handleMedicineCatalog() {
        authService.requirePermission(Permission.VIEW_PHARMACY_CATALOG);
        List<Medicine> meds = pharmacyCatalogService.searchMedicines("", false);
        System.out.println("ID | SKU | Medicine | Category | Sellable Stock | Reorder | INR | Rx");
        for (Medicine m : meds) {
            System.out.printf("%d | %s | %s | %s | %d | %d | %s | %s%n",
                    m.getMedicineId(), m.getSkuCode(), m.getName(), m.getCategory(),
                    m.getStockQty(), m.getReorderLevel(), m.getUnitPrice(),
                    m.isPrescriptionRequired() ? "YES" : "NO");
        }
    }

    private int assignedDoctor(User user) {
        return doctorRepository.findAllActive(user.getBranchId()).stream().filter(d -> java.util.Objects.equals(d.getUserId(), user.getUserId())).findFirst().orElseThrow(() -> new ValidationException("No doctor profile assigned.")).getDoctorId();
    }

    private void handleOutstandingPayment(User user) {
        authService.requireRole(Role.ADMIN, Role.BILLING, Role.RECEPTION);
        String invoice = promptNonEmptyString("Existing invoice number: ");
        BigDecimal amount = promptBigDecimal("Payment received (INR): ", new BigDecimal("0.01"));
        PaymentMode mode = promptPaymentMode();
        String ref = mode == PaymentMode.UPI ? promptNonEmptyString("Bank-confirmed UPI reference: ") : null;
        if (!"yes".equalsIgnoreCase(promptNonEmptyString("Confirm payment received? Type yes: "))) return;
        BigDecimal due = new OutstandingPaymentService().record(user.getBranchId(),invoice,amount,mode,ref,user.getUserId());
        printSuccess("Payment saved. Remaining INR " + due.toPlainString());
    }

    private void printPatientTable(List<Patient> list) {
        System.out.println("+" + "-".repeat(16) + "+" + "-".repeat(24) + "+" + "-".repeat(14) + "+" + "-".repeat(12) + "+" + "-".repeat(10) + "+" + "-".repeat(16) + "+");
        System.out.printf("| %-14s | %-22s | %-12s | %-10s | %-8s | %-14s |%n", "UHID", "Full Name", "Phone", "Age/Gender", "Blood", "Referral");
        System.out.println("+" + "-".repeat(16) + "+" + "-".repeat(24) + "+" + "-".repeat(14) + "+" + "-".repeat(12) + "+" + "-".repeat(10) + "+" + "-".repeat(16) + "+");
        for (Patient p : list) {
            String ageGender = p.getAge() + "/" + (p.getGender() != null ? p.getGender().name().substring(0, 1) : "-");
            System.out.printf("| %-14s | %-22s | %-12s | %-10s | %-8s | %-14s |%n",
                    truncate(p.getUhid(), 14),
                    truncate(p.getFullName(), 22),
                    truncate(p.getPhone(), 12),
                    truncate(ageGender, 10),
                    truncate(p.getBloodGroup() == null ? "-" : p.getBloodGroup(), 8),
                    truncate(p.getReferralSource() == null ? "Walk-in" : p.getReferralSource(), 14));
        }
        System.out.println("+" + "-".repeat(16) + "+" + "-".repeat(24) + "+" + "-".repeat(14) + "+" + "-".repeat(12) + "+" + "-".repeat(10) + "+" + "-".repeat(16) + "+");
    }

    private void printDoctorsTable(List<Doctor> list) {
        System.out.println("\n+" + "-".repeat(6) + "+" + "-".repeat(24) + "+" + "-".repeat(20) + "+" + "-".repeat(14) + "+" + "-".repeat(14) + "+");
        System.out.printf("| %-4s | %-22s | %-18s | %-12s | %-12s |%n", "ID", "Doctor Name", "Specialization", "New Fee", "Followup Fee");
        System.out.println("+" + "-".repeat(6) + "+" + "-".repeat(24) + "+" + "-".repeat(20) + "+" + "-".repeat(14) + "+" + "-".repeat(14) + "+");
        for (Doctor d : list) {
            System.out.printf("| %-4d | %-22s | %-18s | INR %-8s | INR %-8s |%n",
                    d.getDoctorId(),
                    truncate(d.getFullName(), 22),
                    truncate(d.getSpecialization(), 18),
                    d.getNewVisitFee().toPlainString(),
                    d.getFollowupFee().toPlainString());
        }
        System.out.println("+" + "-".repeat(6) + "+" + "-".repeat(24) + "+" + "-".repeat(20) + "+" + "-".repeat(14) + "+" + "-".repeat(14) + "+");
    }

    private void printQueueTable(List<Appointment> list) {
        System.out.println("\n+" + "-".repeat(8) + "+" + "-".repeat(12) + "+" + "-".repeat(12) + "+" + "-".repeat(10) + "+" + "-".repeat(14) + "+" + "-".repeat(16) + "+");
        System.out.printf("| %-6s | %-10s | %-10s | %-8s | %-12s | %-14s |%n", "Token", "Appt ID", "Slot Time", "Doctor", "Visit Type", "Status");
        System.out.println("+" + "-".repeat(8) + "+" + "-".repeat(12) + "+" + "-".repeat(12) + "+" + "-".repeat(10) + "+" + "-".repeat(14) + "+" + "-".repeat(16) + "+");
        for (Appointment a : list) {
            System.out.printf("| #%-5d | %-10d | %-10s | Doc #%-5d | %-12s | %-14s |%n",
                    a.getTokenNo(), a.getAppointmentId(), a.getSlotTime(), a.getDoctorId(), a.getVisitType(), a.getStatus());
        }
        System.out.println("+" + "-".repeat(8) + "+" + "-".repeat(12) + "+" + "-".repeat(12) + "+" + "-".repeat(10) + "+" + "-".repeat(14) + "+" + "-".repeat(16) + "+");
    }

    private void printBedsTable(List<Bed> list) {
        System.out.println("\n+" + "-".repeat(8) + "+" + "-".repeat(20) + "+" + "-".repeat(14) + "+" + "-".repeat(16) + "+" + "-".repeat(12) + "+");
        System.out.printf("| %-6s | %-18s | %-12s | %-14s | %-10s |%n", "Bed ID", "Ward Name", "Bed Number", "Daily Rate", "Status");
        System.out.println("+" + "-".repeat(8) + "+" + "-".repeat(20) + "+" + "-".repeat(14) + "+" + "-".repeat(16) + "+" + "-".repeat(12) + "+");
        for (Bed b : list) {
            System.out.printf("| %-6d | %-18s | %-12s | INR %-10s | %-10s |%n",
                    b.getBedId(), truncate(b.getWardName(), 18), truncate(b.getBedNumber(), 12),
                    b.getDailyRate().toPlainString(), b.getStatus());
        }
        System.out.println("+" + "-".repeat(8) + "+" + "-".repeat(20) + "+" + "-".repeat(14) + "+" + "-".repeat(16) + "+" + "-".repeat(12) + "+");
    }

    private void printActiveAdmissionsTable(List<IpdAdmission> list) {
        System.out.println("\n+" + "-".repeat(8) + "+" + "-".repeat(12) + "+" + "-".repeat(10) + "+" + "-".repeat(10) + "+" + "-".repeat(22) + "+");
        System.out.printf("| %-6s | %-10s | %-8s | %-8s | %-20s |%n", "Adm ID", "Patient ID", "Doctor", "Bed ID", "Admitted At");
        System.out.println("+" + "-".repeat(8) + "+" + "-".repeat(12) + "+" + "-".repeat(10) + "+" + "-".repeat(10) + "+" + "-".repeat(22) + "+");
        for (IpdAdmission a : list) {
            System.out.printf("| %-6d | %-10d | Doc #%-4d | Bed #%-4d | %-20s |%n",
                    a.getAdmissionId(), a.getPatientId(), a.getDoctorId(), a.getBedId(),
                    a.getAdmittedAt().toString().replace("T", " "));
        }
        System.out.println("+" + "-".repeat(8) + "+" + "-".repeat(12) + "+" + "-".repeat(10) + "+" + "-".repeat(10) + "+" + "-".repeat(22) + "+");
    }

    private void printInvoiceSummary(Invoice inv, Path pdfPath, String waUrl) {
        System.out.println("\n" + "=".repeat(56));
        System.out.printf("  INVOICE RECEIPT : %s [%s]%n", inv.getInvoiceNo(), inv.getStatus());
        System.out.println("=".repeat(56));
        System.out.printf("  Subtotal Amount   : INR %s%n", inv.getSubtotal().toPlainString());
        System.out.printf("  Discount Applied  : INR %s%n", inv.getDiscount().toPlainString());
        System.out.printf("  Waived Amount     : INR %s%n", inv.getWaivedAmount().toPlainString());
        System.out.printf("  Net Billable Total: INR %s%n", inv.getTotalAmount().toPlainString());
        System.out.printf("  Paid Amount       : INR %s%n", inv.getPaidAmount().toPlainString());
        System.out.printf("  Outstanding Due   : INR %s%n", inv.getBalanceDue().toPlainString());
        System.out.println("-".repeat(56));
        if (pdfPath != null) {
            System.out.println("  PDF Receipt Path  : " + pdfPath.toAbsolutePath());
        }
        if (waUrl != null) {
            System.out.println("  WhatsApp Share URL: " + waUrl);
        }
        System.out.println("=".repeat(56));
    }

    // =========================================================================
    // INPUT PROMPT HELPERS WITH CANCELLATION SUPPORT
    // =========================================================================
    private String promptNonEmptyString(String label) {
        while (true) {
            System.out.print(label);
            String val = scanner.nextLine().trim();
            if ("cancel".equalsIgnoreCase(val)) throw new CancelOperationException();
            if (!val.isEmpty()) return val;
            printWarning("Field cannot be empty. Type 'cancel' to return to menu.");
        }
    }

    private String promptIndianPhone(String label) {
        while (true) {
            System.out.print(label);
            String raw = scanner.nextLine().trim();
            if ("cancel".equalsIgnoreCase(raw)) throw new CancelOperationException();
            String clean = raw.replaceAll("[\\s\\-\\+]", "");
            if (clean.startsWith("91") && clean.length() == 12) {
                clean = clean.substring(2);
            }
            if (clean.matches("^[6-9]\\d{9}$")) {
                return clean;
            }
            printWarning("Invalid phone number. Must be a 10-digit Indian mobile number starting with 6, 7, 8, or 9.");
        }
    }

    private int promptInt(String label, int min, int max) {
        while (true) {
            System.out.print(label);
            String input = scanner.nextLine().trim();
            if ("cancel".equalsIgnoreCase(input)) throw new CancelOperationException();
            try {
                int val = Integer.parseInt(input);
                if (val >= min && val <= max) {
                    return val;
                }
                printWarning("Number must be between " + min + " and " + max + ".");
            } catch (NumberFormatException e) {
                printWarning("Invalid input. Please enter a valid integer.");
            }
        }
    }

    private BigDecimal promptBigDecimal(String label, BigDecimal min) {
        while (true) {
            System.out.print(label);
            String input = scanner.nextLine().trim();
            if ("cancel".equalsIgnoreCase(input)) throw new CancelOperationException();
            if (input.isEmpty()) input = "0.00";
            try {
                BigDecimal val = new BigDecimal(input);
                if ((min == null || val.compareTo(min) >= 0) && val.stripTrailingZeros().scale() <= 2 && val.compareTo(new BigDecimal("99999999.99")) <= 0) {
                    return val.setScale(2);
                }
                printWarning("Enter a valid INR amount with at most 2 decimal places.");
            } catch (NumberFormatException e) {
                printWarning("Invalid decimal amount. Please enter a valid number (e.g. 500.00).");
            }
        }
    }

    private Gender promptGender() {
        while (true) {
            System.out.print("Gender [1. MALE, 2. FEMALE, 3. OTHER]: ");
            String input = scanner.nextLine().trim();
            if ("cancel".equalsIgnoreCase(input)) throw new CancelOperationException();
            switch (input.toUpperCase()) {
                case "1", "MALE", "M" -> { return Gender.MALE; }
                case "2", "FEMALE", "F" -> { return Gender.FEMALE; }
                case "3", "OTHER", "O" -> { return Gender.OTHER; }
                default -> printWarning("Invalid gender. Enter 1 (Male), 2 (Female), or 3 (Other).");
            }
        }
    }

    private VisitType promptVisitType() {
        while (true) {
            System.out.print("Visit Type [1. NEW, 2. FOLLOW_UP, 3. EMERGENCY]: ");
            String input = scanner.nextLine().trim();
            if ("cancel".equalsIgnoreCase(input)) throw new CancelOperationException();
            switch (input.toUpperCase()) {
                case "1", "NEW" -> { return VisitType.NEW; }
                case "2", "FOLLOW_UP", "FOLLOWUP" -> { return VisitType.FOLLOW_UP; }
                case "3", "EMERGENCY" -> { return VisitType.EMERGENCY; }
                default -> printWarning("Invalid visit type. Choose 1, 2, or 3.");
            }
        }
    }

    private PaymentMode promptPaymentMode() {
        while (true) {
            System.out.print("Payment Mode [1. CASH, 2. UPI, 3. CARD]: ");
            String input = scanner.nextLine().trim();
            if ("cancel".equalsIgnoreCase(input)) throw new CancelOperationException();
            switch (input.toUpperCase()) {
                case "1", "CASH" -> { return PaymentMode.CASH; }
                case "2", "UPI" -> { return PaymentMode.UPI; }
                case "3", "CARD" -> { return PaymentMode.CARD; }
                default -> printWarning("Invalid payment mode. Choose 1 (Cash), 2 (UPI), or 3 (Card).");
            }
        }
    }

    private LocalDate promptDate(String label, boolean allowTodayDefault) {
        while (true) {
            System.out.print(label);
            String input = scanner.nextLine().trim();
            if ("cancel".equalsIgnoreCase(input)) throw new CancelOperationException();
            if (input.isEmpty() && allowTodayDefault) {
                return LocalDate.now();
            }
            try {
                LocalDate d = LocalDate.parse(input);
                if (d.isBefore(LocalDate.now())) {
                    printWarning("Date cannot be in the past. Today is " + LocalDate.now());
                    continue;
                }
                return d;
            } catch (DateTimeParseException e) {
                printWarning("Invalid date format. Please use YYYY-MM-DD (e.g. " + LocalDate.now() + ").");
            }
        }
    }

    private LocalTime promptTime(String label) {
        while (true) {
            System.out.print(label);
            String input = scanner.nextLine().trim();
            if ("cancel".equalsIgnoreCase(input)) throw new CancelOperationException();
            try {
                LocalTime t = LocalTime.parse(input);
                if (t.isBefore(LocalTime.of(8, 0)) || t.isAfter(LocalTime.of(21, 0))) {
                    printWarning("Appointment slot must be within clinic hours (08:00 to 21:00).");
                    continue;
                }
                return t;
            } catch (DateTimeParseException e) {
                printWarning("Invalid time format. Please use HH:MM (24-hour, e.g. 10:30).");
            }
        }
    }

    private int promptDoctorId(List<Doctor> doctors) {
        Set<Integer> validIds = new HashSet<>();
        for (Doctor d : doctors) validIds.add(d.getDoctorId());
        while (true) {
            int id = promptInt("Select Doctor ID from list above: ", 1, 999999);
            if (validIds.contains(id)) {
                return id;
            }
            printWarning("Doctor ID " + id + " is not an active doctor. Please select from the displayed table.");
        }
    }

    private String truncate(String val, int maxLen) {
        if (val == null) return "-";
        return val.length() <= maxLen ? val : val.substring(0, maxLen - 1) + "…";
    }

    private void printBanner() {
        System.out.println("=".repeat(64));
        System.out.println("  " + DatabaseConfig.getProperty("hospital.name"));
        System.out.println("  Plan Tier : " + ClinicTierConfig.getActivePlan());
        System.out.println("  Interface : Core Java CLI Console (FYMCA Academic Project)");
        System.out.println("=".repeat(64));
    }

    private void printSuccess(String msg) {
        System.out.println("\n[SUCCESS] " + msg);
    }

    private void printInfo(String msg) {
        System.out.println("[INFO] " + msg);
    }

    private void printWarning(String msg) {
        System.out.println("[WARNING] " + msg);
    }

    private void printError(String msg) {
        System.out.println("[ERROR] " + msg);
    }

    private String readSecurePassword(String prompt) {

        boolean echoDisabled = false;

        try {
            Process process = new ProcessBuilder(
                    "sh", "-c", "stty -echo < /dev/tty")
                    .redirectError(ProcessBuilder.Redirect.INHERIT)
                    .start();

            echoDisabled = process.waitFor() == 0;

            if (!echoDisabled) {
                throw new IllegalStateException(
                        "Secure password input is unavailable."
                );
            }

            System.out.print(prompt);
            System.out.flush();

            return scanner.nextLine();

        } catch (InterruptedException e) {

            Thread.currentThread().interrupt();

            throw new IllegalStateException(
                    "Password input interrupted.", e
            );

        } catch (java.io.IOException e) {

            throw new IllegalStateException(
                    "Unable to initialize secure password input.", e
            );

        } finally {

            if (echoDisabled) {
                try {
                    new ProcessBuilder(
                            "sh", "-c", "stty echo < /dev/tty")
                            .inheritIO()
                            .start()
                            .waitFor();

                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();

                } catch (java.io.IOException e) {
                    System.err.println(
                            "Unable to restore terminal echo. Run: stty echo"
                    );
                }
            }

            System.out.println();
        }
    }

    private String readSecurePassword() {
        return readSecurePassword("Password: ");
    }

    private void handleChangePassword() {

        authService.requirePermission(
                Permission.CHANGE_PASSWORD
        );

        System.out.println("\n" + "-".repeat(50));
        System.out.println("  CHANGE MY PASSWORD");
        System.out.println("-".repeat(50));

        System.out.println("Password requirements:");
        System.out.println(" - Minimum 12 characters");
        System.out.println(" - Maximum 72 UTF-8 bytes");
        System.out.println(" - Must differ from current password");
        System.out.println(" - Common passwords are not allowed");
        System.out.println(" - Type 'cancel' to return to menu");

        String currentPassword =
                readSecurePassword("Current Password: ");

        if ("cancel".equals(currentPassword)) {
            return;
        }

        String newPassword =
                readSecurePassword("New Password: ");

        if ("cancel".equals(newPassword)) {
            return;
        }

        String confirmPassword =
                readSecurePassword("Confirm New Password: ");

        if ("cancel".equals(confirmPassword)) {
            return;
        }

        authService.changePassword(
                currentPassword,
                newPassword,
                confirmPassword
        );

        System.out.println(
                "\n[SUCCESS] Password changed successfully!"
        );

        System.out.println(
                "[INFO] Please log in again using your new password."
        );
    }

    private void handleStaffManagement() {

        authService.requirePermission(
                Permission.MANAGE_STAFF
        );

        StaffManagementService staffService =
                new StaffManagementService(
                        new StaffRepository(),
                        authService
                );

        while (true) {

            authService.requirePermission(
                    Permission.MANAGE_STAFF
            );

            System.out.println("\n" + "=".repeat(55));
            System.out.println("       CAREPLUS - STAFF MANAGEMENT");
            System.out.println("=".repeat(55));

            System.out.println("1. Register New Employee");
            System.out.println("2. View All Employees");
            System.out.println("3. Search Employee");
            System.out.println("4. Update Employee Details");
            System.out.println("5. Change Employee Role");
            System.out.println("6. Activate Employee Account");
            System.out.println("7. Deactivate Employee Account");
            System.out.println("8. Reset Employee Password");
            System.out.println("0. Back to Main Menu");

            System.out.print("\nEnter your choice: ");

            String choice = scanner.nextLine().trim();

            try {

                switch (choice) {

                    case "1" -> registerNewStaff(staffService);

                    case "2" -> {

                        var employees = staffService.getAllStaff();

                        if (employees.isEmpty()) {
                            System.out.println("No employees found.");
                        }

                        for (StaffSummary employee : employees) {
                            printStaffDetails(employee);
                        }
                    }

                    case "3" -> printStaffDetails(
                            staffService.getStaffById(readStaffId())
                    );

                    case "4" -> {

                        int id = readStaffId();

                        System.out.print("New Full Name: ");
                        String name = scanner.nextLine();

                        staffService.updateFullName(id, name);

                        System.out.println(
                                "[SUCCESS] Employee details updated."
                        );
                    }

                    case "5" -> {

                        int id = readStaffId();
                        Role role = readStaffRole();

                        if (confirmStaffAction()) {

                            staffService.changeRole(id, role);

                            System.out.println(
                                    "[SUCCESS] Employee role updated."
                            );
                        }
                    }

                    case "6" -> {

                        int id = readStaffId();

                        if (confirmStaffAction()) {

                            staffService.activateStaff(id);

                            System.out.println(
                                    "[SUCCESS] Employee activated."
                            );
                        }
                    }

                    case "7" -> {

                        int id = readStaffId();

                        if (confirmStaffAction()) {

                            staffService.deactivateStaff(id);

                            System.out.println(
                                    "[SUCCESS] Employee deactivated."
                            );
                        }
                    }

                    case "8" -> resetEmployeePassword(staffService);

                    case "0" -> {
                        return;
                    }

                    default -> System.out.println(
                            "[WARNING] Invalid menu option."
                    );
                }

            } catch (NumberFormatException e) {

                System.out.println(
                        "[WARNING] Enter a valid employee ID."
                );

            } catch (ValidationException e) {

                System.out.println(
                        "[WARNING] " + e.getMessage()
                );

            } catch (com.hms.exception.DatabaseException e) {

                System.out.println(
                        "[ERROR] Staff operation failed."
                );
            }
        }
    }

    private int readStaffId() {

        System.out.print("Employee ID: ");

        return Integer.parseInt(
                scanner.nextLine().trim()
        );
    }

    private Role readStaffRole() {

        System.out.println("\nAvailable Roles:");

        for (Role role : Role.values()) {
            System.out.println(" - " + role.name());
        }

        System.out.print("Enter Role: ");

        try {

            return Role.valueOf(
                    scanner.nextLine().trim()
                            .toUpperCase(java.util.Locale.ROOT)
            );

        } catch (IllegalArgumentException e) {

            throw new ValidationException(
                    "Invalid employee role."
            );
        }
    }

    private boolean confirmStaffAction() {

        System.out.print(
                "Confirm this operation (yes/no): "
        );

        boolean confirmed = "yes".equalsIgnoreCase(
                scanner.nextLine().trim()
        );

        if (!confirmed) {
            System.out.println("[INFO] Operation cancelled.");
        }

        return confirmed;
    }

    private void printStaffDetails(StaffSummary staff) {

        System.out.println("-".repeat(55));

        System.out.println("Employee ID   : " + staff.userId());
        System.out.println("Username      : " + staff.username());
        System.out.println("Full Name     : " + staff.fullName());
        System.out.println("Role          : " + staff.role());
        System.out.println("Branch ID     : " + staff.branchId());

        System.out.println("Account Status: "
                + (staff.active() ? "ACTIVE" : "INACTIVE"));

        System.out.println("Password Change Required: "
                + (staff.mustChangePassword() ? "YES" : "NO"));

        System.out.println("Created At    : " + staff.createdAt());

        System.out.println("Last Login    : "
                + (staff.lastLoginAt() == null
                    ? "Not recorded"
                    : staff.lastLoginAt()));

        System.out.println("-".repeat(55));
    }

    private void registerNewStaff(
            StaffManagementService staffService) {

        System.out.println("\nREGISTER NEW EMPLOYEE");

        System.out.print("Username: ");
        String username = scanner.nextLine();

        System.out.print("Full Name: ");
        String fullName = scanner.nextLine();

        Role role = readStaffRole();

        String password =
                readSecurePassword("Temporary Password: ");

        String confirmation =
                readSecurePassword("Confirm Password: ");

        if (!confirmStaffAction()) {
            return;
        }

        int employeeId = staffService.registerStaff(
                username,
                fullName,
                role,
                password,
                confirmation
        );

        System.out.println(
                "[SUCCESS] Employee registered successfully."
        );

        System.out.println("Employee ID: " + employeeId);
    }

    private void resetEmployeePassword(
            StaffManagementService staffService) {

        System.out.println("\nRESET EMPLOYEE PASSWORD");

        int id = readStaffId();

        StaffSummary staff = staffService.getStaffById(id);

        printStaffDetails(staff);

        String password =
                readSecurePassword("New Temporary Password: ");

        String confirmation =
                readSecurePassword("Confirm Temporary Password: ");

        if (!confirmStaffAction()) {
            return;
        }

        staffService.resetStaffPassword(
                id,
                password,
                confirmation
        );

        System.out.println(
                "[SUCCESS] Employee password reset."
        );
    }

    private void auditDatabaseBackup(
            User actor,
            AuditOutcome outcome) {

        try {

            auditService.record(
                    actor,
                    AuditAction.DATABASE_BACKUP,
                    "DATABASE",
                    "hms_cmd_manual",
                    outcome
            );

        } catch (RuntimeException e) {

            System.err.println(
                    "[SECURITY WARNING] Backup audit recording failed."
            );
        }
    }

    private void handleViewAuditLogs() {

        authService.requirePermission(
                Permission.VIEW_AUDIT_LOGS
        );

        System.out.println("\n" + "=".repeat(70));
        System.out.println("       CAREPLUS - SECURITY AUDIT LOGS");
        System.out.println("=".repeat(70));

        System.out.println("1. View latest 25 events");
        System.out.println("2. View latest 50 events");
        System.out.println("3. View latest 100 events");
        System.out.println("0. Back to Main Menu");

        System.out.print("\nEnter your choice: ");

        String choice = scanner.nextLine().trim();

        int limit = switch (choice) {
            case "1" -> 25;
            case "2" -> 50;
            case "3" -> 100;
            default -> 0;
        };

        if (limit == 0) {
            return;
        }

        var logs = auditService.getRecentLogs(
                authService,
                limit
        );

        if (logs.isEmpty()) {

            System.out.println("No audit records found.");

        } else {

            for (var log : logs) {

                System.out.println("-".repeat(70));

                System.out.println(
                        "Audit ID   : " + log.auditId());

                System.out.println(
                        "Employee   : " + log.actorUsername());

                System.out.println(
                        "Action     : " + log.action());

                System.out.println(
                        "Outcome    : " + log.outcome());

                System.out.println(
                        "Target Type: " + log.targetType());

                System.out.println(
                        "Target ID  : " + log.targetId());

                if (log.details() != null) {
                    System.out.println(
                            "Details    : " + log.details());
                }

                System.out.println(
                        "Timestamp  : " + log.createdAt());
            }

            System.out.println("-".repeat(70));

            System.out.println(
                    "Total records displayed: " + logs.size()
            );
        }

        try {

            auditService.record(
                    authService.getCurrentUser(),
                    AuditAction.AUDIT_LOG_VIEWED,
                    "AUDIT",
                    String.valueOf(limit),
                    AuditOutcome.SUCCESS
            );

        } catch (RuntimeException e) {

            System.err.println(
                    "[SECURITY WARNING] Audit viewing event "
                    + "could not be recorded."
            );
        }
    }

    private void handlePatientManagement(User user) {
        authService.requirePermission(Permission.VIEW_PATIENT_PROFILE);

        while (true) {
            System.out.println("\n" + "=".repeat(60));
            System.out.println("       CAREPLUS - PATIENT MANAGEMENT");
            System.out.println("=".repeat(60));
            System.out.println("1. Register New Patient");
            System.out.println("2. Search Patients");
            System.out.println("3. View Patient Profile");
            System.out.println("4. Update Patient Information");
            System.out.println("5. View Patient Visit History");
            System.out.println("6. Review Potential Duplicate Patients");
            System.out.println("7. Change Patient Record Status");
            System.out.println("0. Back to Main Menu");
            System.out.print("\nEnter your choice: ");

            String choice = scanner.nextLine().trim();

            try {
                switch (choice) {
                    case "1" -> handleRegisterPatient(user);
                    case "2" -> handleSearchPatients();
                    case "3" -> handleViewPatientProfile(user);
                    case "4" -> handleUpdatePatient(user);
                    case "5" -> handleViewPatientHistory(user);
                    case "6" -> handleReviewDuplicatePatients();
                    case "7" -> handleChangePatientStatus();
                    case "0" -> {
                        return;
                    }
                    default -> printWarning("Invalid menu option.");
                }
            } catch (CancelOperationException ce) {
                printInfo("Operation cancelled.");
            } catch (ValidationException ve) {
                printWarning("Validation Error: " + ve.getMessage());
            } catch (HmsException he) {
                printError("Action Failed: " + he.getMessage());
            }
        }
    }

    private Patient resolvePatientFromPrompt() {
        System.out.print("Enter Patient UHID (or numeric ID, or 'cancel'): ");
        String input = scanner.nextLine().trim();
        if ("cancel".equalsIgnoreCase(input)) {
            throw new CancelOperationException();
        }
        if (input.matches("^\\d+$")) {
            return patientService.findById(Integer.parseInt(input));
        }
        return patientService.findByUhid(input);
    }

    private void handleViewPatientProfile(User user) {
        authService.requirePermission(Permission.VIEW_PATIENT_PROFILE);
        Patient p = resolvePatientFromPrompt();

        System.out.println("\n" + "-".repeat(60));
        System.out.println("  PATIENT PROFILE");
        System.out.println("-".repeat(60));
        System.out.println("Patient ID   : " + p.getPatientId());
        System.out.println("UHID         : " + p.getUhid());
        System.out.println("Full Name    : " + p.getFullName());
        System.out.println("Status       : " + (p.isActive() ? "ACTIVE" : "INACTIVE"));
        System.out.println("Gender / Age : " + p.getGender() + " / " + p.getAge()
                + (p.getDateOfBirth() != null ? " (DOB: " + p.getDateOfBirth() + ")" : ""));
        System.out.println("Mobile       : " + p.getPhone());
        if (p.getAltPhone() != null) {
            System.out.println("Alt Mobile   : " + p.getAltPhone());
        }
        if (p.getEmail() != null) {
            System.out.println("Email        : " + p.getEmail());
        }
        if (p.getAbhaId() != null) {
            System.out.println("ABHA ID      : " + p.getAbhaId());
        }
        System.out.println("Referral     : " + p.getReferralSource());
        System.out.println("Address      : " + formatAddressSummary(p));
        if (p.getEmergencyContactName() != null || p.getEmergencyContactPhone() != null) {
            System.out.println("Emergency    : "
                    + (p.getEmergencyContactName() == null ? "-" : p.getEmergencyContactName())
                    + " (" + (p.getEmergencyContactRelation() == null ? "-" : p.getEmergencyContactRelation()) + ") "
                    + (p.getEmergencyContactPhone() == null ? "" : p.getEmergencyContactPhone()));
        }

        // Clinical details restricted to clinical/reception/admin roles (hidden from BILLING)
        if (user.getRole() != Role.BILLING) {
            System.out.println("Blood Group  : " + (p.getBloodGroup() == null ? "-" : p.getBloodGroup()));
            System.out.println("Allergies    : " + (p.getAllergies() == null ? "None recorded" : p.getAllergies()));
        }
        System.out.println("Registered   : " + p.getCreatedAt());
        System.out.println("-".repeat(60));
    }

    private void handleUpdatePatient(User user) {
        authService.requirePermission(Permission.UPDATE_PATIENT);
        Patient existing = resolvePatientFromPrompt();
        java.time.LocalDateTime expectedUpdatedAt = existing.getUpdatedAt();

        System.out.println("\nUpdating Patient " + existing.getUhid() + " (press Enter to keep current value):");

        System.out.print("Full Name [" + existing.getFullName() + "]: ");
        String name = scanner.nextLine().trim();
        if (!name.isEmpty()) {
            existing.setFullName(name);
        }

        System.out.print("Mobile [" + existing.getPhone() + "]: ");
        String phone = scanner.nextLine().trim();
        if (!phone.isEmpty()) {
            existing.setPhone(phone);
        }

        System.out.print("Alternate Mobile [" + (existing.getAltPhone() == null ? "" : existing.getAltPhone()) + "]: ");
        String alt = scanner.nextLine().trim();
        if (!alt.isEmpty()) {
            existing.setAltPhone(alt);
        }

        System.out.print("Email [" + (existing.getEmail() == null ? "" : existing.getEmail()) + "]: ");
        String email = scanner.nextLine().trim();
        if (!email.isEmpty()) {
            existing.setEmail(email);
        }

        System.out.print("Blood Group [" + (existing.getBloodGroup() == null ? "" : existing.getBloodGroup()) + "]: ");
        String blood = scanner.nextLine().trim();
        if (!blood.isEmpty()) {
            existing.setBloodGroup(blood);
        }

        System.out.print("Address [" + (existing.getAddress() == null ? "" : existing.getAddress()) + "]: ");
        String addr = scanner.nextLine().trim();
        if (!addr.isEmpty()) {
            existing.setAddress(addr);
        }

        System.out.print("City [" + (existing.getCity() == null ? "" : existing.getCity()) + "]: ");
        String city = scanner.nextLine().trim();
        if (!city.isEmpty()) {
            existing.setCity(city);
        }

        System.out.print("State [" + (existing.getState() == null ? "" : existing.getState()) + "]: ");
        String state = scanner.nextLine().trim();
        if (!state.isEmpty()) {
            existing.setState(state);
        }

        System.out.print("PIN Code [" + (existing.getPinCode() == null ? "" : existing.getPinCode()) + "]: ");
        String pin = scanner.nextLine().trim();
        if (!pin.isEmpty()) {
            existing.setPinCode(pin);
        }

        System.out.print("Emergency Contact Name [" + (existing.getEmergencyContactName() == null ? "" : existing.getEmergencyContactName()) + "]: ");
        String ecName = scanner.nextLine().trim();
        if (!ecName.isEmpty()) {
            existing.setEmergencyContactName(ecName);
        }

        System.out.print("Emergency Contact Phone [" + (existing.getEmergencyContactPhone() == null ? "" : existing.getEmergencyContactPhone()) + "]: ");
        String ecPhone = scanner.nextLine().trim();
        if (!ecPhone.isEmpty()) {
            existing.setEmergencyContactPhone(ecPhone);
        }

        System.out.print("Referral Source [" + (existing.getReferralSource() == null ? "" : existing.getReferralSource()) + "]: ");
        String ref = scanner.nextLine().trim();
        if (!ref.isEmpty()) {
            existing.setReferralSource(ref);
        }

        if (!confirmStaffAction()) {
            return;
        }

        Patient updated = patientService.updatePatient(existing, expectedUpdatedAt);
        printSuccess("Updated patient record " + updated.getUhid() + " successfully.");
    }

    private void handleViewPatientHistory(User user) {
        authService.requirePermission(Permission.VIEW_PATIENT_HISTORY);
        Patient target = resolvePatientFromPrompt();
        PatientHistorySummary summary = patientService.getPatientHistory(target.getPatientId());

        System.out.println("\n" + "=".repeat(64));
        System.out.println("  PATIENT VISIT HISTORY | " + summary.patient().getUhid()
                + " | " + summary.patient().getFullName());
        System.out.println("=".repeat(64));

        if (user.getRole() != Role.BILLING) {
            System.out.println("\n--- OPD Appointments (" + summary.appointments().size() + ") ---");
            for (Appointment a : summary.appointments()) {
                System.out.printf("  #%d | %s %s | Token %d | Doctor ID %d | %s | %s%n",
                        a.getAppointmentId(), a.getAppointmentDate(), a.getSlotTime(),
                        a.getTokenNo(), a.getDoctorId(), a.getVisitType(), a.getStatus());
            }

            System.out.println("\n--- IPD Admissions (" + summary.ipdAdmissions().size() + ") ---");
            for (IpdAdmission ipd : summary.ipdAdmissions()) {
                System.out.printf("  #%d | Bed ID %d | Doctor ID %d | %s | %s%n",
                        ipd.getAdmissionId(), ipd.getBedId(), ipd.getDoctorId(),
                        ipd.getStatus(), ipd.getAdmissionNotes() == null ? "-" : ipd.getAdmissionNotes());
            }
        }

        if (user.getRole() != Role.DOCTOR) {
            System.out.println("\n--- Invoices (" + summary.invoices().size() + ") ---");
            for (Invoice inv : summary.invoices()) {
                System.out.printf("  %s | Total INR %s | Paid INR %s | Due INR %s | %s%n",
                        inv.getInvoiceNo(), inv.getTotalAmount(), inv.getPaidAmount(),
                        inv.getBalanceDue(), inv.getStatus());
            }
            System.out.printf("  Summary -> Billed: INR %s | Paid: INR %s | Outstanding: INR %s%n",
                    summary.totalBilled(), summary.totalPaid(), summary.totalOutstanding());
        }
    }

    private void handleReviewDuplicatePatients() {
        authService.requirePermission(Permission.SEARCH_PATIENT);
        System.out.print("Enter Mobile Number (optional): ");
        String phone = scanner.nextLine().trim();
        System.out.print("Enter Full Name (optional): ");
        String name = scanner.nextLine().trim();
        System.out.print("Enter ABHA ID (optional): ");
        String abha = scanner.nextLine().trim();

        Patient probe = new Patient();
        probe.setPhone(phone.isEmpty() ? null : phone);
        probe.setFullName(name);
        probe.setAbhaId(abha.isEmpty() ? null : abha);

        List<Patient> matches = patientService.findPotentialDuplicates(probe);
        if (matches.isEmpty()) {
            printInfo("No potential duplicate patients found.");
            return;
        }
        printPatientTable(matches);
    }

    private void handleChangePatientStatus() {
        authService.requirePermission(Permission.MANAGE_PATIENT_STATUS);
        Patient target = resolvePatientFromPrompt();
        System.out.printf("Patient %s (%s) is currently %s.%n",
                target.getUhid(), target.getFullName(), target.isActive() ? "ACTIVE" : "INACTIVE");
        boolean nextActive = !target.isActive();
        System.out.print("Set status to " + (nextActive ? "ACTIVE" : "INACTIVE") + "? (yes/no): ");
        if (!"yes".equalsIgnoreCase(scanner.nextLine().trim())) {
            printInfo("Operation cancelled.");
            return;
        }
        patientService.setPatientActiveStatus(target.getPatientId(), nextActive);
        printSuccess("Patient " + target.getUhid() + " is now " + (nextActive ? "ACTIVE." : "INACTIVE."));
    }

    private String formatAddressSummary(Patient p) {
        List<String> parts = new ArrayList<>();
        if (p.getAddress() != null) parts.add(p.getAddress());
        if (p.getCity() != null) parts.add(p.getCity());
        if (p.getState() != null) parts.add(p.getState());
        if (p.getPinCode() != null) parts.add(p.getPinCode());
        return parts.isEmpty() ? "-" : String.join(", ", parts);
    }

    // =========================================================================
    // 19. DOCTOR & DEPARTMENT MANAGEMENT (ADMIN)
    // =========================================================================
    private void handleDoctorAndDepartmentManagement(User user) {
        authService.requirePermission(Permission.MANAGE_DOCTORS);

        while (true) {
            System.out.println("\n" + "=".repeat(60));
            System.out.println("     CAREPLUS - DOCTOR & DEPARTMENT MANAGEMENT");
            System.out.println("=".repeat(60));
            System.out.println("1. Manage Departments");
            System.out.println("2. Register New Doctor");
            System.out.println("3. View All Doctors");
            System.out.println("4. Search Doctor");
            System.out.println("5. View Doctor Profile");
            System.out.println("6. Update Doctor Details");
            System.out.println("7. Manage Doctor Schedule");
            System.out.println("8. Manage Doctor Leave");
            System.out.println("9. Check Doctor Availability");
            System.out.println("10. Update Consultation Fee");
            System.out.println("11. Activate Doctor");
            System.out.println("12. Deactivate Doctor");
            System.out.println("0. Back to Main Menu");
            System.out.print("\nEnter your choice: ");

            String choice = scanner.nextLine().trim();
            try {
                switch (choice) {
                    case "1" -> handleDepartmentSubmenu();
                    case "2" -> handleRegisterDoctor();
                    case "3" -> printDoctorsTable(doctorService.getAllDoctors(false));
                    case "4" -> {
                        String kw = promptNonEmptyString("Search Doctor (ID, Name, Specialization, or Department): ");
                        List<Doctor> matches = doctorService.searchDoctors(kw);
                        if (matches.isEmpty()) {
                            printWarning("No matching doctors found.");
                        } else {
                            printDoctorsTable(matches);
                        }
                    }
                    case "5" -> printDoctorProfile(doctorService.getDoctorById(
                            promptInt("Doctor ID: ", 1, Integer.MAX_VALUE)));
                    case "6" -> handleUpdateDoctorDetails();
                    case "7" -> handleManageDoctorSchedule();
                    case "8" -> handleManageDoctorLeave(user);
                    case "9" -> handleCheckDoctorAvailability(user);
                    case "10" -> handleUpdateDoctorFee();
                    case "11" -> {
                        int id = promptInt("Doctor ID to Activate: ", 1, Integer.MAX_VALUE);
                        if (confirmStaffAction()) {
                            doctorService.setDoctorActiveStatus(id, true);
                            printSuccess("Doctor activated (employee account synchronized).");
                        }
                    }
                    case "12" -> {
                        int id = promptInt("Doctor ID to Deactivate: ", 1, Integer.MAX_VALUE);
                        if (confirmStaffAction()) {
                            doctorService.setDoctorActiveStatus(id, false);
                            printSuccess("Doctor deactivated (employee account synchronized).");
                        }
                    }
                    case "0" -> {
                        return;
                    }
                    default -> printWarning("Invalid menu option.");
                }
            } catch (CancelOperationException ce) {
                printInfo("Operation cancelled.");
            } catch (ValidationException ve) {
                printWarning("Validation Error: " + ve.getMessage());
            } catch (HmsException he) {
                printError("Action Failed: " + he.getMessage());
            }
        }
    }

    private void handleDepartmentSubmenu() {
        authService.requirePermission(Permission.MANAGE_DEPARTMENTS);
        while (true) {
            System.out.println("\n--- DEPARTMENT MANAGEMENT ---");
            System.out.println("1. View All Departments");
            System.out.println("2. Search Department");
            System.out.println("3. Create Department");
            System.out.println("4. Update Department");
            System.out.println("5. Activate Department");
            System.out.println("6. Deactivate Department");
            System.out.println("0. Back");
            System.out.print("Choice: ");

            String c = scanner.nextLine().trim();
            switch (c) {
                case "1" -> printDepartmentsTable(departmentService.getDepartments(false));
                case "2" -> {
                    String kw = promptNonEmptyString("Search Department (Code or Name): ");
                    printDepartmentsTable(departmentService.searchDepartments(kw));
                }
                case "3" -> {
                    String code = promptNonEmptyString("Department Code (e.g. CARD): ");
                    String name = promptNonEmptyString("Department Name (e.g. Cardiology): ");
                    System.out.print("Description (optional): ");
                    String desc = scanner.nextLine().trim();
                    Department created = departmentService.createDepartment(code, name, desc);
                    printSuccess("Department created: " + created.getName() + " [" + created.getCode() + "]");
                }
                case "4" -> {
                    int id = promptInt("Department ID: ", 1, Integer.MAX_VALUE);
                    String code = promptNonEmptyString("New Department Code: ");
                    String name = promptNonEmptyString("New Department Name: ");
                    System.out.print("Description (optional): ");
                    String desc = scanner.nextLine().trim();
                    departmentService.updateDepartment(id, code, name, desc);
                    printSuccess("Department updated.");
                }
                case "5" -> {
                    int id = promptInt("Department ID to Activate: ", 1, Integer.MAX_VALUE);
                    departmentService.setDepartmentActiveStatus(id, true);
                    printSuccess("Department activated.");
                }
                case "6" -> {
                    int id = promptInt("Department ID to Deactivate: ", 1, Integer.MAX_VALUE);
                    departmentService.setDepartmentActiveStatus(id, false);
                    printSuccess("Department deactivated.");
                }
                case "0" -> {
                    return;
                }
                default -> printWarning("Invalid option.");
            }
        }
    }

    private void printDepartmentsTable(List<Department> list) {
        if (list.isEmpty()) {
            printInfo("No departments found.");
            return;
        }
        System.out.println("-".repeat(70));
        for (Department d : list) {
            System.out.printf("ID=%d | Code=%-8s | Name=%-22s | Active=%s%n",
                    d.getDepartmentId(), d.getCode(), d.getName(), d.isActive() ? "YES" : "NO");
        }
        System.out.println("-".repeat(70));
    }

    private void handleRegisterDoctor() {
        System.out.println("\n--- REGISTER NEW DOCTOR ---");
        String username = promptNonEmptyString("Login Username: ");
        String tempPass = readSecurePassword("Temporary Password: ");
        String confirmPass = readSecurePassword("Confirm Temporary Password: ");

        Doctor d = new Doctor();
        d.setFullName(promptNonEmptyString("Full Name (e.g. Dr. Kavita Rao): "));
        printDepartmentsTable(departmentService.getDepartments(true));
        System.out.print("Department ID (optional - press Enter to skip): ");
        String deptIn = scanner.nextLine().trim();
        if (!deptIn.isEmpty()) {
            d.setDepartmentId(Integer.parseInt(deptIn));
        }
        d.setSpecialization(promptNonEmptyString("Specialization: "));
        System.out.print("Qualification (e.g. MBBS, MD): ");
        d.setQualification(scanner.nextLine().trim());
        System.out.print("Medical Registration No (optional): ");
        d.setRegistrationNo(scanner.nextLine().trim());
        System.out.print("Registration Council/Authority (required if reg no provided): ");
        d.setRegistrationCouncil(scanner.nextLine().trim());
        d.setExperienceYears(promptInt("Years of Experience (0-80): ", 0, 80));
        System.out.print("Contact Mobile (10 digits, optional): ");
        d.setContactPhone(scanner.nextLine().trim());
        System.out.print("Email (optional): ");
        d.setEmail(scanner.nextLine().trim());
        d.setNewVisitFee(promptBigDecimal("New Visit Consultation Fee (INR): ", BigDecimal.ZERO));
        d.setFollowupFee(promptBigDecimal("Follow-up Consultation Fee (INR): ", BigDecimal.ZERO));
        System.out.print("OPD Room No (e.g. OPD-3, optional): ");
        d.setRoomNo(scanner.nextLine().trim());
        System.out.print("Employment Type (FULL_TIME / VISITING / CONSULTANT, Enter for FULL_TIME): ");
        String empType = scanner.nextLine().trim();
        d.setEmploymentType(empType.isEmpty() ? "FULL_TIME" : empType);

        if (!confirmStaffAction()) {
            return;
        }
        Doctor saved = doctorService.registerDoctor(username, tempPass, confirmPass, d);
        printSuccess("Doctor registered atomically! Doctor ID: " + saved.getDoctorId() + ", User ID: " + saved.getUserId());
    }

    private void printDoctorProfile(Doctor d) {
        System.out.println("\n" + "-".repeat(60));
        System.out.println("  DOCTOR PROFILE");
        System.out.println("-".repeat(60));
        System.out.println("Doctor ID      : " + d.getDoctorId());
        System.out.println("Linked User ID : " + (d.getUserId() == null ? "Not linked" : d.getUserId()));
        System.out.println("Full Name      : " + d.getFullName());
        System.out.println("Department     : " + (d.getDepartmentName() == null ? "-" : d.getDepartmentName()));
        System.out.println("Specialization : " + d.getSpecialization());
        System.out.println("Qualification  : " + (d.getQualification() == null ? "-" : d.getQualification()));
        System.out.println("Reg No/Council : " + (d.getRegistrationNo() == null ? "-" : d.getRegistrationNo() + " (" + d.getRegistrationCouncil() + ")"));
        System.out.println("Experience     : " + d.getExperienceYears() + " years");
        System.out.println("Fees (New/Fup) : INR " + d.getNewVisitFee() + " / INR " + d.getFollowupFee());
        System.out.println("OPD Room       : " + (d.getRoomNo() == null ? "-" : d.getRoomNo()));
        System.out.println("Employment     : " + d.getEmploymentType());
        System.out.println("Status         : " + (d.isActive() ? "ACTIVE" : "INACTIVE")
                + " | Accepting Appointments: " + (d.isAvailableForAppointments() ? "YES" : "NO"));
        System.out.println("-".repeat(60));
    }

    private void handleUpdateDoctorDetails() {
        int id = promptInt("Doctor ID to Update: ", 1, Integer.MAX_VALUE);
        Doctor d = doctorService.getDoctorById(id);
        java.time.OffsetDateTime expected = d.getUpdatedAt();

        System.out.print("Full Name [" + d.getFullName() + "]: ");
        String name = scanner.nextLine().trim();
        if (!name.isEmpty()) d.setFullName(name);

        System.out.print("Specialization [" + d.getSpecialization() + "]: ");
        String spec = scanner.nextLine().trim();
        if (!spec.isEmpty()) d.setSpecialization(spec);

        System.out.print("Department ID [" + (d.getDepartmentId() == null ? "" : d.getDepartmentId()) + "]: ");
        String deptIn = scanner.nextLine().trim();
        if (!deptIn.isEmpty()) d.setDepartmentId(Integer.parseInt(deptIn));

        System.out.print("OPD Room [" + (d.getRoomNo() == null ? "" : d.getRoomNo()) + "]: ");
        String room = scanner.nextLine().trim();
        if (!room.isEmpty()) d.setRoomNo(room);

        System.out.print("Accepting Appointments (yes/no) [" + (d.isAvailableForAppointments() ? "yes" : "no") + "]: ");
        String avail = scanner.nextLine().trim();
        if ("yes".equalsIgnoreCase(avail)) d.setAvailableForAppointments(true);
        else if ("no".equalsIgnoreCase(avail)) d.setAvailableForAppointments(false);

        if (!confirmStaffAction()) return;
        doctorService.updateDoctorProfile(d, expected);
        printSuccess("Doctor profile updated.");
    }

    private void handleUpdateDoctorFee() {
        int id = promptInt("Doctor ID: ", 1, Integer.MAX_VALUE);
        BigDecimal newFee = promptBigDecimal("New Visit Fee (INR): ", BigDecimal.ZERO);
        BigDecimal fupFee = promptBigDecimal("Follow-up Fee (INR): ", BigDecimal.ZERO);
        if (!confirmStaffAction()) return;
        doctorService.updateConsultationFee(id, newFee, fupFee);
        printSuccess("Consultation fees updated (historical invoices remain unchanged).");
    }

    private void handleManageDoctorSchedule() {
        int id = promptInt("Doctor ID: ", 1, Integer.MAX_VALUE);
        List<DoctorSchedule> existing = doctorScheduleService.getSchedulesForDoctor(id);
        System.out.println("\nExisting Schedules:");
        for (DoctorSchedule s : existing) {
            System.out.printf("  ID=%d | %s | %s-%s | %d min | Max %d | Active=%s%n",
                    s.getScheduleId(), s.getDayOfWeek(), s.getStartTime(), s.getEndTime(),
                    s.getSlotDurationMinutes(), s.getMaxAppointments(), s.isActive() ? "YES" : "NO");
        }
        System.out.println("1. Add Weekly Session  2. Deactivate Session  0. Back");
        String c = scanner.nextLine().trim();
        if ("1".equals(c)) {
            DoctorSchedule s = new DoctorSchedule();
            s.setDoctorId(id);
            s.setDayOfWeek(java.time.DayOfWeek.valueOf(
                    promptNonEmptyString("Day of Week (e.g. MONDAY): ").toUpperCase(java.util.Locale.ROOT)));
            s.setStartTime(promptTime("Session Start (HH:MM): "));
            s.setEndTime(promptTime("Session End (HH:MM): "));
            s.setSlotDurationMinutes(promptInt("Slot Duration Minutes (5-120): ", 5, 120));
            s.setMaxAppointments(promptInt("Max Appointments (1-200): ", 1, 200));
            doctorScheduleService.createSchedule(s);
            printSuccess("Doctor schedule saved.");
        } else if ("2".equals(c)) {
            int sid = promptInt("Schedule ID to Deactivate: ", 1, Integer.MAX_VALUE);
            doctorScheduleService.deactivateSchedule(sid);
            printSuccess("Schedule deactivated.");
        }
    }

    private void handleManageDoctorLeave(User user) {
        int id = promptInt("Doctor ID: ", 1, Integer.MAX_VALUE);
        List<DoctorLeave> leaves = doctorScheduleService.getLeavesForDoctor(id);
        for (DoctorLeave l : leaves) {
            System.out.printf("  Leave ID=%d | %s to %s | FullDay=%s | Status=%s%n",
                    l.getLeaveId(), l.getLeaveStartDate(), l.getLeaveEndDate(), l.isFullDay(), l.getStatus());
        }
        System.out.println("1. Add Leave  2. Cancel Leave  0. Back");
        String c = scanner.nextLine().trim();
        if ("1".equals(c)) {
            DoctorLeave l = new DoctorLeave();
            l.setDoctorId(id);
            l.setLeaveStartDate(promptDate("Leave Start Date (YYYY-MM-DD): ", false));
            l.setLeaveEndDate(promptDate("Leave End Date (YYYY-MM-DD): ", false));
            System.out.print("Full-day leave? (yes/no): ");
            boolean full = !"no".equalsIgnoreCase(scanner.nextLine().trim());
            l.setFullDay(full);
            if (!full) {
                l.setStartTime(promptTime("Unavailable From (HH:MM): "));
                l.setEndTime(promptTime("Unavailable Until (HH:MM): "));
            }
            List<Appointment> affected = doctorScheduleService.getAffectedAppointmentsForLeave(
                    user.getBranchId(), id, l.getLeaveStartDate(), l.getLeaveEndDate());
            if (!affected.isEmpty()) {
                printWarning(affected.size() + " existing appointment(s) fall within this leave window and may need rescheduling.");
            }
            doctorScheduleService.addLeave(l);
            printSuccess("Doctor leave recorded.");
        } else if ("2".equals(c)) {
            int lid = promptInt("Leave ID to Cancel: ", 1, Integer.MAX_VALUE);
            doctorScheduleService.cancelLeave(lid);
            printSuccess("Doctor leave cancelled.");
        }
    }

    private void handleCheckDoctorAvailability(User user) {
        int id = promptInt("Doctor ID: ", 1, Integer.MAX_VALUE);
        LocalDate date = promptDate("Date (YYYY-MM-DD, Enter for Today): ", true);
        List<LocalTime> slots = doctorScheduleService.getAvailableSlots(user.getBranchId(), id, date);
        if (slots.isEmpty()) {
            printWarning("No available slots for Doctor ID " + id + " on " + date + ".");
        } else {
            printInfo("Available slots on " + date + ": " + slots);
        }
    }

    // =========================================================================
    // 20. DOCTOR DASHBOARD
    // =========================================================================
    private void handleDoctorDashboard(User user) {
        authService.requirePermission(Permission.VIEW_DOCTOR_DASHBOARD);
        Doctor doc = doctorService.getDoctorForUser(user.getBranchId(), user.getUserId());

        System.out.println("\n" + "=".repeat(60));
        System.out.println("  DOCTOR DASHBOARD | " + doc.getFullName()
                + (doc.getDepartmentName() == null ? "" : " (" + doc.getDepartmentName() + ")"));
        System.out.println("=".repeat(60));

        LocalDate today = LocalDate.now(DoctorScheduleService.HOSPITAL_ZONE);
        List<Appointment> todayAppts = doctorScheduleService.getDoctorAppointments(
                user.getBranchId(), doc.getDoctorId(), today);

        System.out.println("Today's Appointments (" + today + "): " + todayAppts.size());
        for (Appointment a : todayAppts) {
            System.out.printf("  Token %-3d | %s | Patient ID %-4d | %-10s | %s%n",
                    a.getTokenNo(), a.getSlotTime(), a.getPatientId(), a.getVisitType(), a.getStatus());
        }

        List<DoctorSchedule> schedules = doctorScheduleService.getSchedulesForDoctor(doc.getDoctorId());
        System.out.println("\nMy Active Work Schedule:");
        if (schedules.isEmpty()) {
            System.out.println("  No weekly sessions configured.");
        } else {
            for (DoctorSchedule s : schedules) {
                if (s.isActive()) {
                    System.out.printf("  %s: %s - %s (slot %d min, cap %d)%n",
                            s.getDayOfWeek(), s.getStartTime(), s.getEndTime(),
                            s.getSlotDurationMinutes(), s.getMaxAppointments());
                }
            }
        }
    }

    // =========================================================================
    // 21. BILLING & PAYMENT MANAGEMENT
    // =========================================================================
    private void handleBillingManagement(User user) {
        authService.requirePermission(Permission.CREATE_INVOICE);

        while (true) {
            System.out.println("\n" + "=".repeat(64));
            System.out.println("          CAREPLUS - BILLING & PAYMENT MANAGEMENT");
            System.out.println("=".repeat(64));
            System.out.println(" 1. Create Appointment Consultation Invoice");
            System.out.println(" 2. Create Multi-item Hospital Invoice");
            System.out.println(" 3. View Invoice Details");
            System.out.println(" 4. Search Invoices");
            System.out.println(" 5. Record Payment (Single or Split)");
            System.out.println(" 6. Collect Outstanding Payment");
            System.out.println(" 7. View Patient Payment History");
            System.out.println(" 8. View Unpaid & Partially Paid Invoices (Aging)");
            System.out.println(" 9. Print or Reprint Invoice");
            System.out.println("10. Print or Reprint Payment Receipt");
            System.out.println("11. Manage Hospital Service Catalog");
            System.out.println("12. Open Cashier Shift");
            System.out.println("13. View Cashier Shift Summary");
            System.out.println("14. Close Cashier Shift");
            System.out.println("15. View Daily / Date-Range Collection Summary");
            System.out.println(" 0. Back to Main Menu");
            System.out.print("\nEnter your choice: ");

            String choice = scanner.nextLine().trim();
            try {
                switch (choice) {
                    case "1" -> handleAppointmentConsultationBilling(user);
                    case "2" -> handleBilling(user);
                    case "3" -> handleViewInvoiceDetails();
                    case "4" -> handleSearchInvoicesMenu();
                    case "5", "6" -> handleRecordSplitOrOutstandingPayment(user);
                    case "7" -> handleViewPatientPayments();
                    case "8" -> handleViewOutstandingAging();
                    case "9" -> handleReprintInvoice(user);
                    case "10" -> handleReprintPaymentReceipt(user);
                    case "11" -> handleServiceCatalogMenu();
                    case "12" -> {
                        BigDecimal opening = promptBigDecimal("Opening Cash Balance (INR): ", BigDecimal.ZERO);
                        CashierShift s = cashierShiftService.openShift(opening);
                        printSuccess("Cashier shift #" + s.getShiftId() + " opened with INR " + s.getOpeningCash());
                    }
                    case "13" -> {
                        var opt = cashierShiftService.getMyOpenShift();
                        if (opt.isEmpty()) {
                            printInfo("You have no open cashier shift.");
                        } else {
                            CashierShift s = opt.get();
                            System.out.println("Shift #" + s.getShiftId() + " | Opened: " + s.getOpenedAt()
                                    + " | Opening Cash: INR " + s.getOpeningCash());
                            System.out.println("Collections by mode: " + cashierShiftService.getShiftPaymentBreakdown(s.getShiftId()));
                            System.out.println("Refunds by mode    : " + cashierShiftRepository.summarizeShiftRefunds(s.getShiftId()));
                        }
                    }
                    case "14" -> {
                        BigDecimal actual = promptBigDecimal("Actual Counted Physical Cash (INR): ", BigDecimal.ZERO);
                        System.out.print("Shift Closing Notes (optional): ");
                        String notes = scanner.nextLine().trim();
                        CashierShift closed = cashierShiftService.closeMyShift(actual, notes);
                        printSuccess("Shift #" + closed.getShiftId() + " closed. Expected Cash: INR "
                                + closed.getExpectedCash() + " | Actual: INR " + closed.getActualCash()
                                + " | Difference: INR " + closed.getCashDifference());
                    }
                    case "15" -> handleFinancialReportSummary();
                    case "0" -> {
                        return;
                    }
                    default -> printWarning("Invalid menu option.");
                }
            } catch (CancelOperationException ce) {
                printInfo("Operation cancelled.");
            } catch (ValidationException | ResourceNotFoundException ve) {
                printWarning(ve.getMessage());
            } catch (HmsException he) {
                printError("Billing Error: " + he.getMessage());
            }
        }
    }

    private void handleAppointmentConsultationBilling(User user) {
        authService.requirePermission(Permission.NON_PHARMACY_BILLING);
        int apptId = promptInt("Appointment ID: ", 1, Integer.MAX_VALUE);
        BigDecimal pay = promptBigDecimal("Initial Payment Amount (INR, 0 for Unpaid): ", BigDecimal.ZERO);
        PaymentMode mode = null;
        String ref = null;
        if (pay.signum() > 0) {
            mode = promptPaymentMode();
            if (mode == PaymentMode.UPI || mode == PaymentMode.CARD || mode == PaymentMode.DEBIT_CARD
                    || mode == PaymentMode.CREDIT_CARD || mode == PaymentMode.BANK_TRANSFER) {
                ref = promptNonEmptyString("Payment Reference / UTR: ");
            }
        }
        Invoice inv = billingService.createAppointmentConsultationInvoice(
                user.getBranchId(), apptId, pay, mode, ref, user.getUserId());
        printSuccess("Consultation Invoice Created: " + inv.getInvoiceNo()
                + " | Total: INR " + inv.getTotalAmount() + " | Due: INR " + inv.getBalanceDue());
    }

    private void handleViewInvoiceDetails() {
        authService.requirePermission(Permission.VIEW_INVOICE);
        String invNo = promptNonEmptyString("Invoice Number: ");
        Invoice inv = invoiceRepository.findByNumber(invNo);
        System.out.println("\nInvoice: " + inv.getInvoiceNo() + " | Status: " + inv.getStatus()
                + " | Total: INR " + inv.getTotalAmount() + " | Paid: INR " + inv.getPaidAmount()
                + " | Due: INR " + inv.getBalanceDue());
        for (InvoiceItem item : inv.getItems()) {
            System.out.printf("  - %-35s [%s] Qty=%d x %s = %s%n",
                    item.getDescription(), item.getItemType(), item.getQuantity(),
                    item.getUnitPrice(), item.getLineTotal());
        }
    }

    private void handleSearchInvoicesMenu() {
        authService.requirePermission(Permission.VIEW_INVOICE);
        System.out.print("Search Invoice No, Patient Name, or UHID (Enter for recent): ");
        String kw = scanner.nextLine().trim();
        List<Invoice> results = invoiceRepository.searchInvoices(kw, null, null, 25);
        if (results.isEmpty()) {
            printInfo("No matching invoices found.");
            return;
        }
        for (Invoice i : results) {
            System.out.printf("  %s | PatientID=%d | Total=INR %s | Paid=INR %s | Due=INR %s | %s%n",
                    i.getInvoiceNo(), i.getPatientId(), i.getTotalAmount(), i.getPaidAmount(),
                    i.getBalanceDue(), i.getStatus());
        }
    }

    private void handleRecordSplitOrOutstandingPayment(User user) {
        authService.requirePermission(Permission.COLLECT_OUTSTANDING_PAYMENT);
        String invNo = promptNonEmptyString("Invoice Number: ");
        List<OutstandingPaymentService.SplitPaymentRequest> parts = new ArrayList<>();
        while (true) {
            BigDecimal amt = promptBigDecimal("Payment Amount (INR): ", new BigDecimal("0.01"));
            PaymentMode mode = promptPaymentMode();
            String ref = null;
            if (mode == PaymentMode.UPI) {
                ref = promptNonEmptyString("Bank-confirmed UPI Reference / UTR: ");
            } else if (mode != PaymentMode.CASH) {
                System.out.print("Reference / Auth Code (optional): ");
                ref = scanner.nextLine().trim();
            }
            parts.add(new OutstandingPaymentService.SplitPaymentRequest(amt, mode, ref));
            System.out.print("Add another payment split for this invoice? (yes/no): ");
            if (!"yes".equalsIgnoreCase(scanner.nextLine().trim())) {
                break;
            }
        }
        List<PaymentRecord> saved = outstandingPaymentService.recordSplitPayments(
                user.getBranchId(), invNo, parts, user.getUserId());
        for (PaymentRecord pr : saved) {
            printSuccess("Recorded " + pr.getPaymentMode() + " INR " + pr.getAmount()
                    + " | Receipt: " + pr.getReceiptNo());
        }
    }

    private void handleViewPatientPayments() {
        authService.requirePermission(Permission.VIEW_INVOICE);
        String invNo = promptNonEmptyString("Invoice Number: ");
        Invoice inv = invoiceRepository.findByNumber(invNo);
        List<PaymentRecord> payments = invoiceRepository.findPaymentsByInvoice(inv.getInvoiceId());
        if (payments.isEmpty()) {
            printInfo("No payments recorded for invoice " + invNo);
            return;
        }
        for (PaymentRecord p : payments) {
            System.out.printf("  %s | INR %s | %s | Ref=%s | Status=%s | %s%n",
                    p.getReceiptNo(), p.getAmount(), p.getPaymentMode(),
                    p.getReferenceNo() == null ? "-" : p.getReferenceNo(),
                    p.getVerificationStatus(), p.getCreatedAt());
        }
    }

    private void handleViewOutstandingAging() {
        authService.requirePermission(Permission.VIEW_INVOICE);
        List<Invoice> list = invoiceRepository.findOutstandingAll(null, null, 50);
        if (list.isEmpty()) {
            printInfo("No unpaid or partially paid invoices found.");
            return;
        }
        LocalDate today = LocalDate.now();
        for (Invoice i : list) {
            long days = i.getCreatedAt() == null ? 0
                    : java.time.temporal.ChronoUnit.DAYS.between(i.getCreatedAt().toLocalDate(), today);
            String bucket = days <= 7 ? "0-7 days" : days <= 30 ? "8-30 days" : days <= 60 ? "31-60 days" : ">60 days";
            System.out.printf("  %s | PatientID=%d | Due=INR %s | %s | Age=%s (%d d)%n",
                    i.getInvoiceNo(), i.getPatientId(), i.getBalanceDue(), i.getStatus(), bucket, days);
        }
    }

    private void handleReprintInvoice(User user) {
        authService.requirePermission(Permission.VIEW_INVOICE);
        String invNo = promptNonEmptyString("Invoice Number to Print/Reprint: ");
        Invoice inv = invoiceRepository.findByNumber(invNo);
        Patient pt = patientService.findById(inv.getPatientId());
        Path pdf = PdfReceiptGenerator.generateInvoicePdf(inv, pt, user.getFullName());
        try {
            auditService.record(user, AuditAction.INVOICE_REPRINTED, "INVOICE", invNo, AuditOutcome.SUCCESS);
        } catch (RuntimeException ignored) {
        }
        printSuccess("Invoice PDF generated (no duplicate payment created): " + pdf.toAbsolutePath());
    }

    private void handleReprintPaymentReceipt(User user) {
        authService.requirePermission(Permission.VIEW_INVOICE);
        String rcptNo = promptNonEmptyString("Receipt Number (e.g. RCPT-...): ");
        PaymentRecord pr = invoiceRepository.findPaymentByReceiptNo(rcptNo)
                .orElseThrow(() -> new ResourceNotFoundException("Payment receipt not found: " + rcptNo));
        Invoice inv = invoiceRepository.findByNumber(pr.getInvoiceNo());
        Patient pt = patientService.findById(inv.getPatientId());
        Path pdf = PdfReceiptGenerator.generatePaymentReceiptPdf(pr, inv, pt);
        try {
            auditService.record(user, AuditAction.RECEIPT_REPRINTED, "PAYMENT", rcptNo, AuditOutcome.SUCCESS);
        } catch (RuntimeException ignored) {
        }
        printSuccess("Payment Receipt PDF generated: " + pdf.toAbsolutePath());
    }

    private void handleServiceCatalogMenu() {
        while (true) {
            System.out.println("\n--- HOSPITAL SERVICE CATALOG ---");
            System.out.println("1. View Active Services  2. Search Services  3. Add Service (Admin)  4. Update Price (Admin)  5. Toggle Status (Admin)  0. Back");
            System.out.print("Choice: ");
            String c = scanner.nextLine().trim();
            switch (c) {
                case "1" -> {
                    for (HospitalService s : serviceCatalogService.getServices(true)) {
                        System.out.printf("  ID=%d | %-10s | %-28s | %-15s | INR %s (Tax %s%%)%n",
                                s.getServiceId(), s.getServiceCode(), s.getServiceName(),
                                s.getCategory(), s.getStandardPrice(), s.getTaxRatePercent());
                    }
                }
                case "2" -> {
                    String kw = promptNonEmptyString("Search Service (Code, Name, Category): ");
                    for (HospitalService s : serviceCatalogService.searchServices(kw)) {
                        System.out.printf("  ID=%d | %-10s | %-28s | INR %s%n",
                                s.getServiceId(), s.getServiceCode(), s.getServiceName(), s.getStandardPrice());
                    }
                }
                case "3" -> {
                    String code = promptNonEmptyString("Service Code (e.g. LAB-CBC): ");
                    String name = promptNonEmptyString("Service Name: ");
                    String cat = promptNonEmptyString("Category (e.g. LABORATORY, RADIOLOGY, PROCEDURE): ");
                    System.out.print("Description (optional): ");
                    String desc = scanner.nextLine().trim();
                    BigDecimal price = promptBigDecimal("Standard Price (INR): ", BigDecimal.ZERO);
                    BigDecimal tax = promptBigDecimal("Tax Rate % (0 for exempt/none): ", BigDecimal.ZERO);
                    HospitalService created = serviceCatalogService.createService(code, name, cat, desc, price, tax, null);
                    printSuccess("Service created: " + created.getServiceName() + " [" + created.getServiceCode() + "]");
                }
                case "4" -> {
                    int id = promptInt("Service ID: ", 1, Integer.MAX_VALUE);
                    BigDecimal price = promptBigDecimal("New Standard Price (INR): ", BigDecimal.ZERO);
                    BigDecimal tax = promptBigDecimal("New Tax Rate %: ", BigDecimal.ZERO);
                    serviceCatalogService.updateServicePrice(id, price, tax);
                    printSuccess("Future service price updated (historical invoices preserved).");
                }
                case "5" -> {
                    int id = promptInt("Service ID: ", 1, Integer.MAX_VALUE);
                    System.out.print("Activate or Deactivate? (activate/deactivate): ");
                    boolean active = "activate".equalsIgnoreCase(scanner.nextLine().trim());
                    serviceCatalogService.setServiceActiveStatus(id, active);
                    printSuccess("Service status updated.");
                }
                case "0" -> {
                    return;
                }
                default -> printWarning("Invalid option.");
            }
        }
    }

    private void handleFinancialReportSummary() {
        authService.requirePermission(Permission.VIEW_FINANCIAL_REPORTS);
        LocalDate from = promptDate("From Date (YYYY-MM-DD, Enter for Today): ", true);
        LocalDate to = promptDate("To Date (YYYY-MM-DD, Enter for Today): ", true);
        FinancialReportSummary rep = invoiceRepository.generateFinancialReport(1, from, to);

        System.out.println("\n" + "=".repeat(60));
        System.out.println("  FINANCIAL SUMMARY (" + from + " to " + to + ")");
        System.out.println("=".repeat(60));
        System.out.println("Gross Finalized Billed : INR " + rep.grossBilled());
        System.out.println("Authorized Discounts   : INR " + rep.totalDiscounts());
        System.out.println("Authorized Waivers     : INR " + rep.totalWaived());
        System.out.println("Credit Notes Applied   : INR " + rep.totalCreditNotes());
        System.out.println("Cancelled Invoices Amt : INR " + rep.cancelledAmount());
        System.out.println("Net Finalized Billed   : INR " + rep.netBilled());
        System.out.println("Gross Collected        : INR " + rep.totalCollected());
        System.out.println("Verified Refunds       : INR " + rep.totalRefunds());
        System.out.println("Net Collections        : INR " + rep.netCollections());
        System.out.println("Outstanding Balance    : INR " + rep.totalOutstanding());
        System.out.println("By Payment Method      : " + rep.collectionsByMethod());
        System.out.println("Refunds By Method      : " + rep.refundsByMethod());
        System.out.println("By Category (Billed)   : " + rep.collectionsByCategory());
        System.out.println("By Department (Paid)   : " + rep.collectionsByDepartment());
    }

    private void handleFinancialApprovalsMenu(User user) {
        authService.requirePermission(Permission.REQUEST_FINANCIAL_ADJUSTMENT);
        while (true) {
            try {
                System.out.println("\n" + "=".repeat(64));
                System.out.println("  REFUNDS, DISCOUNTS & FINANCIAL APPROVALS");
                System.out.println("=".repeat(64));
                System.out.println("  [1]  Request Percentage Discount");
                System.out.println("  [2]  Request Fixed Discount");
                System.out.println("  [3]  Request Payment Refund (Full / Partial)");
                System.out.println("  [4]  Request Invoice Cancellation (Unpaid Only)");
                System.out.println("  [5]  Request Credit Note / Financial Adjustment");
                System.out.println("  [6]  View My Approval Requests");
                System.out.println("  [7]  View Pending Approval Requests (Approvers)");
                System.out.println("  [8]  Approve Request (Approvers)");
                System.out.println("  [9]  Reject Request (Approvers)");
                System.out.println("  [10] Execute Approved Request");
                System.out.println("  [11] View Refund History & Reprint Refund Receipt PDF");
                System.out.println("  [12] View Credit Notes & Reprint Credit Note PDF");
                System.out.println("  [13] Configure Discount Policy (Admin)");
                System.out.println("  [0]  Back to Main Menu");
                System.out.println("-".repeat(64));
                System.out.print("Select Option: ");
                if (!scanner.hasNextLine()) return;
                String choice = scanner.nextLine().trim();

                switch (choice) {
                    case "1" -> {
                        String invNo = promptNonEmptyString("Invoice Number (e.g., INV-...): ");
                        BigDecimal pct = promptBigDecimal("Discount Percentage (e.g., 5.00): ", BigDecimal.ZERO);
                        String reason = promptNonEmptyString("Reason for Discount: ");
                        FinancialApprovalRequest req = financialApprovalService.requestPercentageDiscount(invNo, pct, reason);
                        printSuccess("Request #" + req.getRequestId() + " submitted [" + req.getStatus() + "] for INR " + req.getRequestedAmount());
                    }
                    case "2" -> {
                        String invNo = promptNonEmptyString("Invoice Number: ");
                        BigDecimal amt = promptBigDecimal("Fixed Discount Amount (INR): ", BigDecimal.ZERO);
                        String reason = promptNonEmptyString("Reason for Discount: ");
                        FinancialApprovalRequest req = financialApprovalService.requestFixedDiscount(invNo, amt, reason);
                        printSuccess("Request #" + req.getRequestId() + " submitted [" + req.getStatus() + "] for INR " + req.getRequestedAmount());
                    }
                    case "3" -> {
                        String invNo = promptNonEmptyString("Invoice Number: ");
                        Invoice inv = invoiceRepository.findByNumber(invNo);
                        List<PaymentRecord> payments = invoiceRepository.findPaymentsByInvoice(inv.getInvoiceId());
                        if (payments.isEmpty()) {
                            printWarning("No payments recorded on invoice " + invNo);
                            break;
                        }
                        System.out.println("Payments on " + invNo + ":");
                        for (PaymentRecord p : payments) {
                            System.out.println("  Payment ID: " + p.getPaymentId() + " | Receipt: " + p.getReceiptNo()
                                    + " | Mode: " + p.getPaymentMode() + " | Amount: INR " + p.getAmount());
                        }
                        int payId = promptInt("Original Payment ID to refund: ", 1, Integer.MAX_VALUE);
                        BigDecimal amt = promptBigDecimal("Refund Amount (INR): ", BigDecimal.ZERO);
                        String reason = promptNonEmptyString("Reason for Refund: ");
                        FinancialApprovalRequest req = financialApprovalService.requestRefund(invNo, payId, amt, reason);
                        printSuccess("Refund request #" + req.getRequestId() + " submitted [" + req.getStatus() + "] for INR " + req.getRequestedAmount());
                    }
                    case "4" -> {
                        String invNo = promptNonEmptyString("Invoice Number to cancel: ");
                        String reason = promptNonEmptyString("Cancellation Reason: ");
                        FinancialApprovalRequest req = financialApprovalService.requestInvoiceCancellation(invNo, reason);
                        printSuccess("Cancellation request #" + req.getRequestId() + " submitted [" + req.getStatus() + "]");
                    }
                    case "5" -> {
                        String invNo = promptNonEmptyString("Invoice Number: ");
                        BigDecimal amt = promptBigDecimal("Credit Note Amount (INR): ", BigDecimal.ZERO);
                        String reason = promptNonEmptyString("Adjustment Reason: ");
                        FinancialApprovalRequest req = financialApprovalService.requestCreditNoteAdjustment(invNo, amt, reason);
                        printSuccess("Credit Note request #" + req.getRequestId() + " submitted [" + req.getStatus() + "] for INR " + req.getRequestedAmount());
                    }
                    case "6" -> {
                        List<FinancialApprovalRequest> mine = financialApprovalService.getMyRequests();
                        if (mine.isEmpty()) printInfo("No financial approval requests found.");
                        for (FinancialApprovalRequest r : mine) printApprovalSummary(r);
                    }
                    case "7" -> {
                        List<FinancialApprovalRequest> pending = financialApprovalService.getPendingRequests();
                        if (pending.isEmpty()) printInfo("No pending financial approval requests.");
                        for (FinancialApprovalRequest r : pending) printApprovalSummary(r);
                    }
                    case "8" -> {
                        int reqId = promptInt("Request ID to Approve: ", 1, Integer.MAX_VALUE);
                        System.out.print("Approval Remarks (optional): ");
                        String notes = scanner.nextLine().trim();
                        FinancialApprovalRequest decided = financialApprovalService.approveRequest(reqId, notes);
                        printSuccess("Request #" + decided.getRequestId() + " APPROVED. Ready for execution.");
                    }
                    case "9" -> {
                        int reqId = promptInt("Request ID to Reject: ", 1, Integer.MAX_VALUE);
                        String notes = promptNonEmptyString("Rejection Reason: ");
                        FinancialApprovalRequest decided = financialApprovalService.rejectRequest(reqId, notes);
                        printSuccess("Request #" + decided.getRequestId() + " REJECTED.");
                    }
                    case "10" -> {
                        int reqId = promptInt("Approved Request ID to Execute: ", 1, Integer.MAX_VALUE);
                        System.out.print("External Reference / Notes (optional, e.g., UPI/Bank Ref): ");
                        String ref = scanner.nextLine().trim();
                        FinancialApprovalRequest executed = financialApprovalService.executeRequest(reqId, ref);
                        printSuccess("Request #" + executed.getRequestId() + " (" + executed.getRequestType() + ") EXECUTED.");
                    }
                    case "11" -> {
                        List<RefundRecord> refunds = financialApprovalService.getRefundHistory();
                        if (refunds.isEmpty()) {
                            printInfo("No refunds recorded.");
                            break;
                        }
                        for (RefundRecord rf : refunds) {
                            System.out.println("  " + rf.getRefundNo() + " | Inv ID: " + rf.getInvoiceId()
                                    + " | Mode: " + rf.getRefundMode() + " | INR " + rf.getRefundAmount()
                                    + " | Status: " + rf.getVerificationStatus());
                        }
                        System.out.print("Enter Refund No to generate/reprint PDF (or Enter to skip): ");
                        String rfNo = scanner.nextLine().trim();
                        if (!rfNo.isEmpty()) {
                            RefundRecord rf = financialApprovalRepository.findRefundByNo(1, rfNo)
                                    .orElseThrow(() -> new ResourceNotFoundException("Refund receipt not found: " + rfNo));
                            Invoice inv = invoiceRepository.findByNumber(
                                    financialApprovalRepository.findInvoiceNoById(rf.getInvoiceId()));
                            Patient pt = patientRepository.findById(inv.getPatientId()).orElse(null);
                            Path pdf = PdfReceiptGenerator.generateRefundReceiptPdf(rf, inv, pt);
                            printSuccess("Refund Receipt PDF generated: " + pdf);
                        }
                    }
                    case "12" -> {
                        List<CreditNote> notes = financialApprovalService.getCreditNotes();
                        if (notes.isEmpty()) {
                            printInfo("No credit notes recorded.");
                            break;
                        }
                        for (CreditNote cn : notes) {
                            System.out.println("  " + cn.getCreditNoteNo() + " | Inv ID: " + cn.getInvoiceId()
                                    + " | INR " + cn.getAmount() + " | Status: " + cn.getStatus()
                                    + " | Reason: " + cn.getReason());
                        }
                        System.out.print("Enter Credit Note No to generate/reprint PDF (or Enter to skip): ");
                        String cnNo = scanner.nextLine().trim();
                        if (!cnNo.isEmpty()) {
                            CreditNote cn = notes.stream()
                                    .filter(c -> cnNo.equalsIgnoreCase(c.getCreditNoteNo()))
                                    .findFirst()
                                    .orElseThrow(() -> new ResourceNotFoundException("Credit note not found: " + cnNo));
                            Invoice inv = invoiceRepository.findByNumber(
                                    financialApprovalRepository.findInvoiceNoById(cn.getInvoiceId()));
                            Patient pt = patientRepository.findById(inv.getPatientId()).orElse(null);
                            Path pdf = PdfReceiptGenerator.generateCreditNotePdf(cn, inv, pt);
                            printSuccess("Credit Note PDF generated: " + pdf);
                        }
                    }
                    case "13" -> {
                        authService.requirePermission(Permission.CONFIGURE_DISCOUNT_POLICY);
                        List<DiscountPolicy> policies = financialApprovalService.getAllPolicies();
                        for (DiscountPolicy p : policies) {
                            System.out.println("  " + p.getPolicyName() + " | Auto-Approve <= " + p.getMaxAutoPercent()
                                    + "% | Max Discount: " + p.getMaxApprovalPercent()
                                    + "% | Max Fixed: INR " + p.getMaxFixedAmount());
                        }
                        String name = promptNonEmptyString("Policy Name (e.g., DEFAULT_CONSERVATIVE): ");
                        BigDecimal selfPct = promptBigDecimal("Max Auto-Approve % (0 for none): ", BigDecimal.ZERO);
                        BigDecimal maxPct = promptBigDecimal("Max Approval Discount %: ", BigDecimal.ZERO);
                        BigDecimal maxFixed = promptBigDecimal("Max Fixed Discount Amount (INR): ", BigDecimal.ZERO);
                        DiscountPolicy saved = financialApprovalService.configureDiscountPolicy(
                                name, selfPct, maxPct, maxFixed, true);
                        printSuccess("Discount policy saved: " + saved.getPolicyName());
                    }
                    case "0" -> {
                        return;
                    }
                    default -> printWarning("Invalid option.");
                }
            } catch (CancelOperationException ce) {
                printInfo("Operation cancelled.");
            } catch (ValidationException | ResourceNotFoundException ve) {
                printWarning(ve.getMessage());
            } catch (HmsException he) {
                printError("Financial Approval Error: " + he.getMessage());
            }
        }
    }

    private void printApprovalSummary(FinancialApprovalRequest r) {
        System.out.println("  #" + r.getRequestId() + " | " + r.getRequestType() + " | " + r.getStatus()
                + " | Inv ID: " + r.getInvoiceId()
                + " | Amount: INR " + r.getRequestedAmount()
                + (r.getDiscountPercent() != null ? " (" + r.getDiscountPercent() + "%)" : "")
                + " | Reason: " + r.getReason());
    }

    private void handlePharmacyManagementMenu(User user) {
        authService.requirePermission(Permission.VIEW_PHARMACY_CATALOG);
        while (true) {
            try {
                System.out.println("\n" + "=".repeat(64));
                System.out.println("  PHARMACY & INVENTORY MANAGEMENT");
                System.out.println("=".repeat(64));
                System.out.println("  [1]  Manage Medicine Catalog");
                System.out.println("  [2]  Search Medicines");
                System.out.println("  [3]  View Medicine Batch Stock");
                System.out.println("  [4]  Manage Suppliers");
                System.out.println("  [5]  Create Purchase Order");
                System.out.println("  [6]  View Purchase Orders");
                System.out.println("  [7]  Approve Purchase Order");
                System.out.println("  [8]  Receive Purchased Medicines (GRN)");
                System.out.println("  [9]  View Supplier Invoices and Payments");
                System.out.println("  [10] Dispense Medicine & Create Pharmacy Invoice (FEFO)");
                System.out.println("  [11] View Stock Movement History");
                System.out.println("  [12] Process Medicine Return Request");
                System.out.println("  [13] Process Supplier Return");
                System.out.println("  [14] Perform Physical Stock Count");
                System.out.println("  [15] Request Stock Adjustment");
                System.out.println("  [16] Review Stock Adjustment Approvals");
                System.out.println("  [17] View Low-Stock and Expiry Alerts");
                System.out.println("  [18] Manage Quarantined and Recalled Batches");
                System.out.println("  [19] Record Expired Stock Disposal");
                System.out.println("  [20] View Pharmacy Reports");
                System.out.println("  [0]  Back to Main Menu");
                System.out.println("-".repeat(64));
                System.out.print("Select Option: ");
                if (!scanner.hasNextLine()) return;
                String choice = scanner.nextLine().trim();

                switch (choice) {
                    case "1" -> handleManageMedicineCatalogSubmenu();
                    case "2" -> {
                        System.out.print("Search Keyword (name/generic/brand/SKU/manufacturer/barcode): ");
                        String kw = scanner.nextLine().trim();
                        List<Medicine> meds = pharmacyCatalogService.searchMedicines(kw, false);
                        if (meds.isEmpty()) printInfo("No medicines found.");
                        for (Medicine m : meds) {
                            System.out.printf("  [%d] %s | %s (Generic: %s, Mfr: %s) | Cat: %s | Stock: %d | INR %s | Rx: %s%n",
                                    m.getMedicineId(), m.getSkuCode(), m.getName(), m.getGenericName(),
                                    m.getManufacturer(), m.getCategory(), m.getStockQty(), m.getUnitPrice(),
                                    m.isPrescriptionRequired() ? "YES" : "NO");
                        }
                    }
                    case "3" -> {
                        int medId = promptInt("Medicine ID: ", 1, Integer.MAX_VALUE);
                        List<MedicineBatch> batches = pharmacyCatalogService.getBatchesForMedicine(medId, false);
                        if (batches.isEmpty()) printInfo("No batches found for medicine ID " + medId);
                        for (MedicineBatch b : batches) {
                            System.out.printf("  Batch #%d [%s] | Status: %s | Avail: %d/%d | Exp: %s | Cost: %s | Sell: %s%s%n",
                                    b.getBatchId(), b.getManufacturerBatchNo(), b.getStatus(),
                                    b.getAvailableQty(), b.getReceivedQty(), b.getExpiryDate(),
                                    b.getPurchaseUnitCost(), b.getSellingUnitPrice(),
                                    b.isLegacyIncomplete() ? " [LEGACY-INCOMPLETE]" : "");
                        }
                    }
                    case "4" -> handleManageSuppliersSubmenu();
                    case "5" -> handleCreatePurchaseOrderUi();
                    case "6" -> {
                        List<PurchaseOrder> pos = procurementService.getPurchaseOrders(null);
                        if (pos.isEmpty()) printInfo("No purchase orders found.");
                        for (PurchaseOrder po : pos) {
                            System.out.printf("  PO #%d [%s] | Supplier: %d | Status: %s | Total: INR %s | Items: %d%n",
                                    po.getPoId(), po.getPoNumber(), po.getSupplierId(),
                                    po.getStatus(), po.getTotalAmount(), po.getItems().size());
                        }
                    }
                    case "7" -> {
                        int poId = promptInt("Purchase Order ID to Approve: ", 1, Integer.MAX_VALUE);
                        PurchaseOrder approved = procurementService.approvePurchaseOrder(poId);
                        printSuccess("Purchase Order " + approved.getPoNumber() + " APPROVED.");
                    }
                    case "8" -> handleReceiveGoodsUi();
                    case "9" -> handleSupplierInvoicesUi();
                    case "10" -> handleFefoDispenseUi(user);
                    case "11" -> {
                        System.out.print("Medicine ID (Enter for all): ");
                        String raw = scanner.nextLine().trim();
                        Integer medId = raw.isEmpty() ? null : Integer.parseInt(raw);
                        List<StockMovement> moves = pharmacyInventoryService.getStockMovements(medId, 50);
                        if (moves.isEmpty()) printInfo("No stock movements found.");
                        for (StockMovement sm : moves) {
                            System.out.printf("  #%d | Med:%d Batch:%d | %s (%s %d) | Ref:%s:%s | %s%n",
                                    sm.getMovementId(), sm.getMedicineId(), sm.getBatchId(),
                                    sm.getMovementType(), sm.getDirection(), sm.getQuantity(),
                                    sm.getReferenceType(), sm.getReferenceId(), sm.getReason());
                        }
                    }
                    case "12" -> {
                        String invNo = promptNonEmptyString("Original Invoice Number: ");
                        Invoice inv = invoiceRepository.findByNumber(invNo);
                        int batchId = promptInt("Original Batch ID: ", 1, Integer.MAX_VALUE);
                        int qty = promptInt("Returned Quantity: ", 1, 10000);
                        String outcome = promptNonEmptyString("Inspection Outcome (INTACT_SEALED / OPENED / DAMAGED / EXPIRED): ");
                        String reason = promptNonEmptyString("Return Reason: ");
                        System.out.print("Request Restock (requires Approver & INTACT_SEALED)? (yes/no): ");
                        boolean restockReq = "yes".equalsIgnoreCase(scanner.nextLine().trim());
                        MedicineReturn mr = pharmacyInventoryService.processPatientReturn(
                                inv.getInvoiceId(), batchId, qty, reason, outcome, restockReq, null);
                        printSuccess("Patient Return " + mr.getReturnNo() + " recorded (restocked=" + mr.isRestocked() + ").");
                    }
                    case "13" -> {
                        int supId = promptInt("Supplier ID: ", 1, Integer.MAX_VALUE);
                        int batchId = promptInt("Batch ID to return: ", 1, Integer.MAX_VALUE);
                        int qty = promptInt("Quantity to return: ", 1, 10000);
                        String reason = promptNonEmptyString("Supplier Return Reason: ");
                        MedicineReturn mr = pharmacyInventoryService.processSupplierReturn(supId, batchId, qty, reason);
                        printSuccess("Supplier Return " + mr.getReturnNo() + " processed.");
                    }
                    case "14", "15" -> {
                        int batchId = promptInt("Batch ID Counted: ", 1, Integer.MAX_VALUE);
                        int counted = promptInt("Actual Physical Counted Quantity: ", 0, 1000000);
                        String code = promptNonEmptyString("Reason Code (DAMAGED / MISSING / OPENING_ERROR / COUNT_DIFF / EXPIRED / AUTHORIZED_CORRECTION): ");
                        String details = promptNonEmptyString("Detailed Reason: ");
                        StockAdjustment adj = pharmacyInventoryService.requestStockAdjustment(batchId, counted, code, details);
                        printSuccess("Stock Adjustment " + adj.getAdjustmentNo() + " [#" + adj.getAdjustmentId()
                                + "] submitted (expected=" + adj.getExpectedQty() + ", counted=" + adj.getCountedQty()
                                + ", diff=" + adj.getDifferenceQty() + ").");
                    }
                    case "16" -> {
                        List<StockAdjustment> pending = pharmacyInventoryService.getStockAdjustments(true);
                        if (pending.isEmpty()) printInfo("No pending stock adjustments.");
                        for (StockAdjustment a : pending) {
                            System.out.printf("  #%d [%s] | Batch:%d | Expected:%d Counted:%d Diff:%d | %s (%s)%n",
                                    a.getAdjustmentId(), a.getAdjustmentNo(), a.getBatchId(),
                                    a.getExpectedQty(), a.getCountedQty(), a.getDifferenceQty(),
                                    a.getReasonCode(), a.getReasonDetails());
                        }
                        System.out.print("Action (approve / reject / execute / skip): ");
                        String act = scanner.nextLine().trim().toLowerCase();
                        if ("approve".equals(act)) {
                            int id = promptInt("Adjustment ID: ", 1, Integer.MAX_VALUE);
                            StockAdjustment a = pharmacyInventoryService.approveStockAdjustment(id);
                            printSuccess("Adjustment #" + a.getAdjustmentId() + " APPROVED.");
                        } else if ("reject".equals(act)) {
                            int id = promptInt("Adjustment ID: ", 1, Integer.MAX_VALUE);
                            StockAdjustment a = pharmacyInventoryService.rejectStockAdjustment(id);
                            printSuccess("Adjustment #" + a.getAdjustmentId() + " REJECTED.");
                        } else if ("execute".equals(act)) {
                            int id = promptInt("Approved Adjustment ID: ", 1, Integer.MAX_VALUE);
                            StockAdjustment a = pharmacyInventoryService.executeStockAdjustment(id);
                            printSuccess("Adjustment #" + a.getAdjustmentId() + " EXECUTED.");
                        }
                    }
                    case "17" -> {
                        PharmacyAlertReport rep = pharmacyInventoryService.getAlerts();
                        System.out.println("Out-of-Stock Medicines   : " + rep.outOfStock().size());
                        System.out.println("Low-Stock Medicines      : " + rep.lowStock().size());
                        System.out.println("Expired Batches (Active) : " + rep.expiredBatches().size());
                        System.out.println("Expiring <= 7 days       : " + rep.expiringWithin7Days().size());
                        System.out.println("Expiring <= 30 days      : " + rep.expiringWithin30Days().size());
                        System.out.println("Expiring <= 60 days      : " + rep.expiringWithin60Days().size());
                        System.out.println("Expiring <= 90 days      : " + rep.expiringWithin90Days().size());
                        System.out.println("Quarantined / Recalled   : " + rep.quarantinedOrRecalled().size());
                        System.out.println("Slow-Moving (90d no sale): " + rep.slowMovingMedicines().size());
                    }
                    case "18" -> {
                        int batchId = promptInt("Batch ID: ", 1, Integer.MAX_VALUE);
                        String act = promptNonEmptyString("Action (quarantine / recall): ");
                        String reason = promptNonEmptyString("Reason: ");
                        if ("recall".equalsIgnoreCase(act)) {
                            pharmacyInventoryService.recallBatch(batchId, reason);
                            printSuccess("Batch #" + batchId + " marked RECALLED.");
                        } else {
                            pharmacyInventoryService.quarantineBatch(batchId, reason);
                            printSuccess("Batch #" + batchId + " marked QUARANTINED.");
                        }
                    }
                    case "19" -> {
                        int batchId = promptInt("Expired Batch ID to Dispose: ", 1, Integer.MAX_VALUE);
                        String reason = promptNonEmptyString("Disposal Reference / Reason: ");
                        pharmacyInventoryService.recordExpiredDisposal(batchId, reason);
                        printSuccess("Expired stock disposal recorded for batch #" + batchId + ".");
                    }
                    case "20" -> {
                        PharmacyFinancialReport rep = pharmacyInventoryService.getFinancialReport();
                        System.out.println("\n--- PHARMACY VALUATION & FINANCIAL SUMMARY ---");
                        System.out.println("Purchase Cost Valuation : INR " + rep.inventoryPurchaseCostValuation()
                                + (rep.costValuationIncomplete() ? " [INCOMPLETE - legacy batches lack cost]" : ""));
                        System.out.println("Retail Stock Value      : INR " + rep.retailStockValue());
                        System.out.println("Total Purchases (GRN)   : INR " + rep.totalPurchases());
                        System.out.println("Supplier Outstanding    : INR " + rep.supplierOutstanding());
                        System.out.println("Pharmacy Sales Revenue  : INR " + rep.pharmacySalesRevenue());
                        System.out.println("Known COGS              : INR " + rep.knownCostOfGoodsSold());
                        System.out.println("Estimated Gross Margin  : INR " + rep.estimatedGrossMargin()
                                + (rep.marginIncomplete() ? " [INCOMPLETE - missing historical cost]" : ""));
                    }
                    case "0" -> {
                        return;
                    }
                    default -> printWarning("Invalid option.");
                }
            } catch (CancelOperationException ce) {
                printInfo("Operation cancelled.");
            } catch (ValidationException | ResourceNotFoundException ve) {
                printWarning(ve.getMessage());
            } catch (NumberFormatException nfe) {
                printWarning("Invalid numeric input.");
            } catch (HmsException he) {
                printError("Pharmacy Error: " + he.getMessage());
            }
        }
    }

    private void handleManageMedicineCatalogSubmenu() {
        System.out.println("Categories: " + pharmacyCatalogService.getActiveCategories());
        System.out.println("  [1] Register New Medicine  [2] Update Medicine  [3] Add Category");
        String op = scanner.nextLine().trim();
        if ("1".equals(op)) {
            Medicine m = new Medicine();
            m.setSkuCode(promptNonEmptyString("SKU / Medicine Code: "));
            m.setName(promptNonEmptyString("Medicine Name: "));
            System.out.print("Generic Name: ");
            m.setGenericName(scanner.nextLine().trim());
            System.out.print("Brand Name: ");
            m.setBrandName(scanner.nextLine().trim());
            System.out.print("Manufacturer: ");
            m.setManufacturer(scanner.nextLine().trim());
            m.setCategory(promptNonEmptyString("Category: "));
            System.out.print("Dosage Strength (e.g., 500mg): ");
            m.setDosageStrength(scanner.nextLine().trim());
            System.out.print("Dosage Form (e.g., Tablet): ");
            m.setDosageForm(scanner.nextLine().trim());
            System.out.print("Unit of Measurement (e.g., STRIP / BOTTLE): ");
            m.setUnitOfMeasurement(scanner.nextLine().trim());
            m.setUnitPrice(promptBigDecimal("Default Selling Price (INR): ", BigDecimal.ZERO));
            m.setReorderLevel(promptInt("Reorder Level: ", 0, 100000));
            System.out.print("Prescription Required? (yes/no): ");
            m.setPrescriptionRequired("yes".equalsIgnoreCase(scanner.nextLine().trim()));
            Medicine saved = pharmacyCatalogService.registerMedicine(m);
            printSuccess("Medicine registered: ID " + saved.getMedicineId() + " [" + saved.getSkuCode() + "]");
        } else if ("2".equals(op)) {
            int id = promptInt("Medicine ID to update: ", 1, Integer.MAX_VALUE);
            Medicine m = pharmacyCatalogService.getMedicine(id);
            System.out.print("New Name (Enter to keep '" + m.getName() + "'): ");
            String name = scanner.nextLine().trim();
            if (!name.isEmpty()) m.setName(name);
            m.setUnitPrice(promptBigDecimal("New Selling Price (INR, current " + m.getUnitPrice() + "): ", BigDecimal.ZERO));
            m.setReorderLevel(promptInt("New Reorder Level (current " + m.getReorderLevel() + "): ", 0, 100000));
            pharmacyCatalogService.updateMedicine(m);
            printSuccess("Medicine #" + id + " updated.");
        } else if ("3".equals(op)) {
            String cat = promptNonEmptyString("New Category Name: ");
            System.out.print("Description: ");
            pharmacyCatalogService.addCategory(cat, scanner.nextLine().trim());
            printSuccess("Category saved.");
        }
    }

    private void handleManageSuppliersSubmenu() {
        System.out.println("  [1] Register Supplier  [2] Search Suppliers  [3] Activate/Deactivate Supplier");
        String op = scanner.nextLine().trim();
        if ("1".equals(op)) {
            Supplier s = new Supplier();
            s.setSupplierCode(promptNonEmptyString("Supplier Code: "));
            s.setBusinessName(promptNonEmptyString("Business Name: "));
            System.out.print("Contact Person: ");
            s.setContactPerson(scanner.nextLine().trim());
            s.setContactNumber(promptNonEmptyString("Contact Number: "));
            System.out.print("Email: ");
            s.setEmail(scanner.nextLine().trim());
            System.out.print("GSTIN (optional): ");
            s.setGstin(scanner.nextLine().trim());
            System.out.print("Drug Licence Reference (optional): ");
            s.setLicenceReference(scanner.nextLine().trim());
            Supplier saved = pharmacyCatalogService.registerSupplier(s);
            printSuccess("Supplier registered: ID " + saved.getSupplierId() + " [" + saved.getSupplierCode() + "]");
        } else if ("2".equals(op)) {
            System.out.print("Keyword (Enter for all): ");
            List<Supplier> list = pharmacyCatalogService.searchSuppliers(scanner.nextLine().trim(), true);
            for (Supplier s : list) {
                System.out.printf("  [%d] %s | %s | Tel: %s | Active: %s%n",
                        s.getSupplierId(), s.getSupplierCode(), s.getBusinessName(), s.getContactNumber(), s.isActive());
            }
        } else if ("3".equals(op)) {
            int id = promptInt("Supplier ID: ", 1, Integer.MAX_VALUE);
            System.out.print("Activate or Deactivate? (activate/deactivate): ");
            boolean active = "activate".equalsIgnoreCase(scanner.nextLine().trim());
            pharmacyCatalogService.setSupplierActive(id, active);
            printSuccess("Supplier status updated.");
        }
    }

    private void handleCreatePurchaseOrderUi() {
        int supId = promptInt("Supplier ID: ", 1, Integer.MAX_VALUE);
        PurchaseOrder po = new PurchaseOrder();
        po.setSupplierId(supId);
        System.out.print("Notes (optional): ");
        po.setNotes(scanner.nextLine().trim());
        while (true) {
            PurchaseOrderItem item = new PurchaseOrderItem();
            item.setMedicineId(promptInt("Medicine ID: ", 1, Integer.MAX_VALUE));
            item.setOrderedQty(promptInt("Ordered Quantity: ", 1, 100000));
            item.setAgreedUnitCost(promptBigDecimal("Agreed Unit Cost (INR): ", BigDecimal.ZERO));
            po.getItems().add(item);
            System.out.print("Add another item? (yes/no): ");
            if (!"yes".equalsIgnoreCase(scanner.nextLine().trim())) break;
        }
        PurchaseOrder created = procurementService.createPurchaseOrder(po);
        printSuccess("Purchase Order created: " + created.getPoNumber() + " [#" + created.getPoId() + "] Total INR " + created.getTotalAmount());
    }

    private void handleReceiveGoodsUi() {
        GoodsReceipt grn = new GoodsReceipt();
        System.out.print("Purchase Order ID (Enter if direct receipt): ");
        String poRaw = scanner.nextLine().trim();
        if (!poRaw.isEmpty()) grn.setPoId(Integer.parseInt(poRaw));
        grn.setSupplierId(promptInt("Supplier ID: ", 1, Integer.MAX_VALUE));
        grn.setSupplierInvoiceNo(promptNonEmptyString("Supplier Invoice No: "));
        while (true) {
            GoodsReceiptItem it = new GoodsReceiptItem();
            if (grn.getPoId() != null) {
                System.out.print("PO Item ID (Enter if none): ");
                String pi = scanner.nextLine().trim();
                if (!pi.isEmpty()) it.setPoItemId(Integer.parseInt(pi));
            }
            it.setMedicineId(promptInt("Medicine ID: ", 1, Integer.MAX_VALUE));
            it.setManufacturerBatchNo(promptNonEmptyString("Manufacturer Batch No: "));
            it.setExpiryDate(promptDate("Expiry Date (YYYY-MM-DD): ", false));
            int rec = promptInt("Received Qty: ", 1, 100000);
            int acc = promptInt("Accepted Qty: ", 0, rec);
            it.setReceivedQty(rec);
            it.setAcceptedQty(acc);
            it.setRejectedQty(rec - acc);
            it.setUnitCost(promptBigDecimal("Purchase Unit Cost (INR): ", BigDecimal.ZERO));
            grn.getItems().add(it);
            System.out.print("Add another received batch? (yes/no): ");
            if (!"yes".equalsIgnoreCase(scanner.nextLine().trim())) break;
        }
        GoodsReceipt saved = procurementService.receiveGoods(grn);
        printSuccess("Goods Receipt processed: " + saved.getGrnNumber() + " | Total Payable: INR " + saved.getTotalAmount());
    }

    private void handleSupplierInvoicesUi() {
        List<SupplierInvoice> list = procurementService.getSupplierInvoices(null, false);
        if (list.isEmpty()) {
            printInfo("No supplier invoices found.");
            return;
        }
        for (SupplierInvoice si : list) {
            System.out.printf("  #%d | Sup:%d | Inv:%s | Total:%s | Paid:%s | Credit:%s | Due:%s | %s%n",
                    si.getSupplierInvoiceId(), si.getSupplierId(), si.getInvoiceNo(),
                    si.getTotalAmount(), si.getPaidAmount(), si.getCreditAmount(),
                    si.getBalanceDue(), si.getStatus());
        }
        System.out.print("Record payment for Supplier Invoice ID (Enter to skip): ");
        String raw = scanner.nextLine().trim();
        if (!raw.isEmpty()) {
            int id = Integer.parseInt(raw);
            BigDecimal amt = promptBigDecimal("Payment Amount (INR): ", new BigDecimal("0.01"));
            String mode = promptNonEmptyString("Payment Mode (NEFT / RTGS / CHEQUE / CASH): ");
            System.out.print("Reference No: ");
            String ref = scanner.nextLine().trim();
            procurementService.recordSupplierPayment(id, amt, mode, ref);
            printSuccess("Supplier payment recorded.");
        }
    }

    private void handleFefoDispenseUi(User user) {
        authService.requirePermission(Permission.DISPENSE_MEDICINE);
        String uhid = promptNonEmptyString("Patient UHID: ");
        Patient patient = patientRepository.findByUhid(uhid)
                .orElseThrow(() -> new ResourceNotFoundException("Patient not found."));
        List<InvoiceItem> items = new ArrayList<>();
        boolean rxConfirmed = false;
        while (true) {
            int medId = promptInt("Medicine ID: ", 1, Integer.MAX_VALUE);
            Medicine med = pharmacyCatalogService.getMedicine(medId);
            if (med.isPrescriptionRequired() && !rxConfirmed) {
                System.out.print("Prescription required for " + med.getName() + ". Confirm valid clinical prescription? (yes/no): ");
                if (!"yes".equalsIgnoreCase(scanner.nextLine().trim())) {
                    throw new ValidationException("Dispensing blocked without prescription confirmation.");
                }
                rxConfirmed = true;
            }
            List<MedicineBatch> fefo = pharmacyCatalogService.getBatchesForMedicine(medId, true);
            System.out.println("Eligible FEFO batches for " + med.getName() + ":");
            for (MedicineBatch b : fefo) {
                System.out.println("  Batch #" + b.getBatchId() + " [" + b.getManufacturerBatchNo()
                        + "] Exp: " + b.getExpiryDate() + " | Avail: " + b.getAvailableQty());
            }
            int qty = promptInt("Quantity to Dispense: ", 1, 10000);
            InvoiceItem it = new InvoiceItem();
            it.setItemType("PHARMACY");
            it.setMedicineId(medId);
            it.setDescription(med.getName());
            it.setQuantity(qty);
            it.setUnitPrice(med.getUnitPrice());
            items.add(it);
            System.out.print("Add another medicine? (yes/no): ");
            if (!"yes".equalsIgnoreCase(scanner.nextLine().trim())) break;
        }
        BigDecimal paid = promptBigDecimal("Payment Received Now (INR, 0 for unpaid): ", BigDecimal.ZERO);
        PaymentMode mode = paid.signum() > 0 ? promptPaymentMode() : null;
        String ref = mode == PaymentMode.UPI ? promptNonEmptyString("UPI Reference: ") : null;
        Invoice inv = billingService.createPharmacyInvoiceWithPrescriptionCheck(
                user.getBranchId(), patient.getPatientId(), items, paid, mode, ref, user.getUserId(), rxConfirmed);
        Path pdf = PdfReceiptGenerator.generateInvoicePdf(inv, patient, user.getFullName());
        printInvoiceSummary(inv, pdf, null);
    }
}
