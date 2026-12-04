package com.hms.integration;

import com.hms.config.DatabaseConfig;
import com.hms.exception.ValidationException;
import com.hms.model.*;
import com.hms.repository.AppointmentRepository;
import com.hms.repository.DoctorRepository;
import com.hms.repository.IpdRepository;
import com.hms.repository.PatientRepository;
import com.hms.service.AppointmentService;
import com.hms.service.BillingService;
import com.hms.service.IpdService;
import com.hms.service.PatientService;
import org.junit.jupiter.api.*;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.Statement;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

@org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable(named = "HMS_RUN_DB_TESTS", matches = "true")
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class CarePlusConcurrencyIntegrationTest {

    private static PatientRepository patientRepository;
    private static DoctorRepository doctorRepository;
    private static AppointmentRepository appointmentRepository;
    private static IpdRepository ipdRepository;

    private static PatientService patientService;
    private static AppointmentService appointmentService;
    private static BillingService billingService;
    private static IpdService ipdService;

    @BeforeAll
    static void initTestSuite() throws Exception {
        String testDbUrl = System.getenv("HMS_TEST_DB_URL");
        if (testDbUrl == null || testDbUrl.isBlank()) {
            throw new IllegalStateException(
                    "HMS_TEST_DB_URL must be explicitly set to an isolated test database when HMS_RUN_DB_TESTS=true.");
        }

        String dbName = extractDatabaseName(testDbUrl).toLowerCase(Locale.ROOT);
        Set<String> protectedDbs = Set.of("hms_cmd_manual", "hms_business_dev", "postgres", "template0", "template1");
        boolean positiveTestName = dbName.startsWith("hms_cmd_test")
                || dbName.startsWith("hms_test_")
                || "hms_cmd_integration".equals(dbName);
        if (protectedDbs.contains(dbName) || !positiveTestName) {
            throw new IllegalStateException(
                    "Refusing to run destructive integration tests against unverified database: " + dbName);
        }

        String appUser = envOrDefault("HMS_DB_USERNAME", "careplus_app");
        String appPassword = System.getenv("HMS_DB_PASSWORD");
        if (appPassword == null) {
            appPassword = DatabaseConfig.getProperty("db.password");
        }

        String adminUser = envOrDefault("HMS_TEST_ADMIN_USER", "postgres");
        String adminPassword = System.getenv("HMS_TEST_ADMIN_PASSWORD");
        if (adminPassword == null) {
            adminPassword = "";
        }

        // Switch application pool to isolated test database using restricted application role
        DatabaseConfig.switchDatabase(testDbUrl, appUser, appPassword);

        patientRepository = new PatientRepository();
        doctorRepository = new DoctorRepository();
        appointmentRepository = new AppointmentRepository();
        ipdRepository = new IpdRepository();

        patientService = new PatientService(patientRepository);
        appointmentService = new AppointmentService(appointmentRepository, doctorRepository);
        billingService = new BillingService();
        ipdService = new IpdService(ipdRepository, billingService);

        // Reset test data using dedicated test admin connection (keeps careplus_app without TRUNCATE)
        try (Connection adminConn = java.sql.DriverManager.getConnection(testDbUrl, adminUser, adminPassword);
             Statement stmt = adminConn.createStatement()) {
            stmt.execute("TRUNCATE TABLE audit_logs, payments, invoice_items, invoices, ipd_admissions, appointments, patients CASCADE;");
            stmt.execute("UPDATE beds SET status = 'AVAILABLE';");
        }
    }

    private static String extractDatabaseName(String jdbcUrl) {
        String stripped = jdbcUrl.replace("jdbc:postgresql://", "");
        String[] parts = stripped.split("/");
        if (parts.length < 2) {
            throw new IllegalArgumentException("Invalid PostgreSQL JDBC URL: " + jdbcUrl);
        }
        return parts[1].split("\\?")[0].trim();
    }

    private static String envOrDefault(String key, String fallback) {
        String val = System.getenv(key);
        return (val == null || val.isBlank()) ? fallback : val.trim();
    }

    @AfterAll
    static void tearDownTestSuite() {
        // Switch back to development database
        DatabaseConfig.shutdown();
    }

    @Test
    @Order(1)
    @DisplayName("Concurrency: 10 concurrent threads registering patients must all receive unique sequential UHIDs")
    void testConcurrentPatientRegistrationUhidSafety() throws Exception {
        int threadCount = 10;
        ExecutorService executor = Executors.newFixedThreadPool(threadCount);
        CountDownLatch startLatch = new CountDownLatch(1);
        CountDownLatch doneLatch = new CountDownLatch(threadCount);

        Set<String> generatedUhids = ConcurrentHashMap.newKeySet();
        List<Throwable> errors = Collections.synchronizedList(new ArrayList<>());

        for (int i = 0; i < threadCount; i++) {
            final int idx = i;
            executor.submit(() -> {
                try {
                    startLatch.await();
                    Patient p = new Patient();
                    p.setFullName("Test Patient " + idx);
                    p.setPhone("98765432" + String.format("%02d", idx));
                    p.setAge(25 + idx);
                    p.setGender(Gender.MALE);
                    Patient saved = patientService.registerPatient(p, false);
                    generatedUhids.add(saved.getUhid());
                } catch (Throwable t) {
                    errors.add(t);
                } finally {
                    doneLatch.countDown();
                }
            });
        }

        startLatch.countDown();
        assertTrue(doneLatch.await(10, TimeUnit.SECONDS), "Concurrent patient registration timed out");
        executor.shutdown();

        assertTrue(errors.isEmpty(), "Errors during concurrent registration: " + errors);
        assertEquals(threadCount, generatedUhids.size(), "Each concurrent registration must receive a unique UHID");
    }

    @Test
    @Order(2)
    @DisplayName("Concurrency: Concurrent booking for the SAME slot must permit exactly ONE booking and reject others")
    void testConcurrentSameSlotAppointmentBooking() throws Exception {
        LocalDate testDate = LocalDate.now().plusDays(2);
        LocalTime slot = LocalTime.of(11, 0);
        int doctorId = 1;

        // Create a patient first
        Patient p = patientService.registerPatient("Slot Conflict Patient", "9898989801", 30, Gender.MALE, null, null, null, null, null);

        int threadCount = 8;
        ExecutorService executor = Executors.newFixedThreadPool(threadCount);
        CountDownLatch startLatch = new CountDownLatch(1);
        CountDownLatch doneLatch = new CountDownLatch(threadCount);

        AtomicInteger successCount = new AtomicInteger(0);
        AtomicInteger conflictCount = new AtomicInteger(0);

        for (int i = 0; i < threadCount; i++) {
            executor.submit(() -> {
                try {
                    startLatch.await();
                    appointmentService.bookAppointment(1, p.getPatientId(), doctorId, testDate, slot, VisitType.NEW, "Fever check");
                    successCount.incrementAndGet();
                } catch (ValidationException ve) {
                    conflictCount.incrementAndGet();
                } catch (Exception ex) {
                    // unexpected
                } finally {
                    doneLatch.countDown();
                }
            });
        }

        startLatch.countDown();
        assertTrue(doneLatch.await(10, TimeUnit.SECONDS));
        executor.shutdown();

        assertEquals(1, successCount.get(), "Exactly one appointment must succeed for the contested slot");
        assertEquals(threadCount - 1, conflictCount.get(), "All other concurrent attempts must be rejected");
    }

    @Test
    @Order(3)
    @DisplayName("Concurrency: Concurrent booking for DIFFERENT slots on same date must receive unique tokens 1..N")
    void testConcurrentDifferentSlotsUniqueDailyTokens() throws Exception {
        LocalDate testDate = LocalDate.now().plusDays(3);
        int doctorId = 1;

        Patient p = patientService.registerPatient("Token Test Patient", "9898989802", 32, Gender.FEMALE, null, null, null, null, null);

        int slotCount = 6;
        ExecutorService executor = Executors.newFixedThreadPool(slotCount);
        CountDownLatch startLatch = new CountDownLatch(1);
        CountDownLatch doneLatch = new CountDownLatch(slotCount);

        Set<Integer> assignedTokens = ConcurrentHashMap.newKeySet();
        List<Throwable> errors = Collections.synchronizedList(new ArrayList<>());

        for (int i = 0; i < slotCount; i++) {
            final int slotHour = 9 + i; // 09:00, 10:00, 11:00, etc.
            executor.submit(() -> {
                try {
                    startLatch.await();
                    Appointment appt = appointmentService.bookAppointment(
                            1, p.getPatientId(), doctorId, testDate, LocalTime.of(slotHour, 0), VisitType.NEW, "Routine checkup"
                    );
                    assignedTokens.add(appt.getTokenNo());
                } catch (Throwable t) {
                    errors.add(t);
                } finally {
                    doneLatch.countDown();
                }
            });
        }

        startLatch.countDown();
        assertTrue(doneLatch.await(10, TimeUnit.SECONDS));
        executor.shutdown();

        assertTrue(errors.isEmpty(), "Unexpected errors: " + errors);
        assertEquals(slotCount, assignedTokens.size(), "Every slot must receive a unique token number");
        for (int i = 1; i <= slotCount; i++) {
            assertTrue(assignedTokens.contains(i), "Tokens must be sequential starting at 1. Missing: " + i);
        }
    }

    @Test
    @Order(4)
    @DisplayName("Concurrency: Two simultaneous admissions cannot occupy the same bed")
    void testConcurrentBedAdmissionConflict() throws Exception {
        Patient p1 = patientService.registerPatient("Bed Patient A", "9898989811", 40, Gender.MALE, null, null, null, null, null);
        Patient p2 = patientService.registerPatient("Bed Patient B", "9898989812", 42, Gender.FEMALE, null, null, null, null, null);
        int bedId = 1;

        ExecutorService executor = Executors.newFixedThreadPool(2);
        CountDownLatch startLatch = new CountDownLatch(1);
        CountDownLatch doneLatch = new CountDownLatch(2);

        AtomicInteger admittedCount = new AtomicInteger(0);
        AtomicInteger rejectedCount = new AtomicInteger(0);

        executor.submit(() -> {
            try {
                startLatch.await();
                ipdService.admitPatient(p1.getPatientId(), 1, bedId, "Post-op recovery");
                admittedCount.incrementAndGet();
            } catch (ValidationException ve) {
                rejectedCount.incrementAndGet();
            } catch (Exception ignored) {
            } finally {
                doneLatch.countDown();
            }
        });

        executor.submit(() -> {
            try {
                startLatch.await();
                ipdService.admitPatient(p2.getPatientId(), 1, bedId, "Observation");
                admittedCount.incrementAndGet();
            } catch (ValidationException ve) {
                rejectedCount.incrementAndGet();
            } catch (Exception ignored) {
            } finally {
                doneLatch.countDown();
            }
        });

        startLatch.countDown();
        assertTrue(doneLatch.await(5, TimeUnit.SECONDS));
        executor.shutdown();

        assertEquals(1, admittedCount.get(), "Only one patient can be admitted to the bed");
        assertEquals(1, rejectedCount.get(), "The competing admission must be rejected because bed is occupied");
    }

    @Test
    @Order(5)
    @DisplayName("Transaction Atomicity: Simulated billing failure during IPD discharge rolls back bed release")
    void testDischargeBillingFailureRollback() {
        Patient p = patientService.registerPatient("Rollback Patient", "9898989821", 50, Gender.MALE, null, null, null, null, null);
        int bedId = 2;

        IpdAdmission adm = ipdService.admitPatient(p.getPatientId(), 1, bedId, "Cardiac observation");
        assertEquals("ADMITTED", adm.getStatus());

        // Bed is occupied
        Bed bedBefore = ipdRepository.findBedById(bedId);
        assertEquals("OCCUPIED", bedBefore.getStatus());

        // Attempt discharge with invalid overpayment (₹999,999.00 on a ~₹1,500 bill)
        assertThrows(ValidationException.class, () ->
                ipdService.dischargeAndGenerateBill(
                        1, adm.getAdmissionId(), Collections.emptyList(),
                        BigDecimal.ZERO, BigDecimal.ZERO, new BigDecimal("999999.00"),
                        PaymentMode.CASH, null, 1
                )
        );

        // Bed must STILL be OCCUPIED because the entire transaction was rolled back!
        Bed bedAfter = ipdRepository.findBedById(bedId);
        assertEquals("OCCUPIED", bedAfter.getStatus(), "Bed release must roll back if billing fails");

        // Admission must STILL be active
        Optional<IpdAdmission> admAfter = ipdRepository.findActiveAdmissionById(adm.getAdmissionId());
        assertTrue(admAfter.isPresent(), "Admission must remain active if discharge billing fails");
    }

    @Test
    @Order(6)
    @DisplayName("Transaction Atomicity: Successful IPD discharge atomically marks discharged and creates bill")
    void testSuccessfulAtomicDischarge() {
        // Locate active admission on Bed 2 from previous test
        List<IpdAdmission> active = ipdService.getActiveAdmissions();
        assertFalse(active.isEmpty());
        IpdAdmission adm = active.get(0);
        int bedId = adm.getBedId();

        // Successful discharge with partial payment
        Invoice inv = ipdService.dischargeAndGenerateBill(
                1, adm.getAdmissionId(), Collections.emptyList(),
                BigDecimal.ZERO, BigDecimal.ZERO, new BigDecimal("500.00"),
                PaymentMode.CASH, "CASH-REC-001", 1
        );

        assertNotNull(inv);
        assertEquals(InvoiceStatus.PARTIAL, inv.getStatus());
        assertEquals(new BigDecimal("500.00"), inv.getPaidAmount());
        assertTrue(inv.getBalanceDue().compareTo(BigDecimal.ZERO) > 0);

        // Bed is now released to AVAILABLE
        Bed releasedBed = ipdRepository.findBedById(bedId);
        assertEquals("AVAILABLE", releasedBed.getStatus(), "Bed must be released to AVAILABLE on successful discharge");

        // Admission is marked DISCHARGED
        Optional<IpdAdmission> activeAfter = ipdRepository.findActiveAdmissionById(adm.getAdmissionId());
        assertFalse(activeAfter.isPresent(), "Admission must no longer be active");

        // Double discharge attempt must fail
        assertThrows(Exception.class, () ->
                ipdService.dischargeAndGenerateBill(
                        1, adm.getAdmissionId(), Collections.emptyList(),
                        BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO,
                        null, null, 1
                ), "Duplicate discharge must be rejected"
        );
    }
}
