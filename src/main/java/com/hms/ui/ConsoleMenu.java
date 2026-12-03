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

    private final AuthService authService = new AuthService(userRepository);
    private final AuditService auditService =
            new AuditService(new AuditRepository());
    private final PatientService patientService =
            new PatientService(patientRepository, authService, auditService);
    private final AppointmentService appointmentService = new AppointmentService(appointmentRepository,
            doctorRepository);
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

        printDoctorsTable(doctors);
        int docId = promptDoctorId(doctors);

        LocalDate apptDate = promptDate("Appointment Date (YYYY-MM-DD, press Enter for Today): ", true);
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

        BigDecimal discount = user.getRole() == Role.ADMIN ? promptBigDecimal("Discount Amount (INR, 0 for none): ", BigDecimal.ZERO) : BigDecimal.ZERO;
        BigDecimal waived = user.getRole() == Role.ADMIN ? promptBigDecimal("Waived Amount (INR, 0 for none): ", BigDecimal.ZERO) : BigDecimal.ZERO;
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
        authService.requireRole(Role.ADMIN, Role.BILLING, Role.RECEPTION, Role.PHARMACIST);
        try (Connection c = DatabaseConfig.getConnection(); PreparedStatement p = c.prepareStatement("SELECT medicine_id,name,batch_no,expiry_date,stock_qty,unit_price FROM medicines WHERE branch_id=1 ORDER BY name,expiry_date"); ResultSet r=p.executeQuery()) {
            System.out.println("ID | Medicine | Batch | Expiry | Stock | INR");
            while(r.next()) System.out.printf("%d | %s | %s | %s | %d | %s%n",r.getInt(1),r.getString(2),r.getString(3),r.getDate(4),r.getInt(5),r.getBigDecimal(6));
        } catch (SQLException e) { throw new DatabaseException("Cannot load catalog.",e); }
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
}
