-- Initial Branch, Staff, Doctors, Pharmacy & Beds
INSERT INTO branches (hospital_name, branch_name, address, phone, reg_no, upi_id)
VALUES ('CarePlus Hospital & Multispecialty Clinic', 'Main Branch', 'Station Road, Badlapur, Maharashtra', '+91 98765 43210', 'MH-REG-2026-001', 'careplushospital@upi')
ON CONFLICT DO NOTHING;

-- Default Password for all demo users: admin123 (BCrypt hash)
INSERT INTO users (branch_id, username, password_hash, full_name, role) VALUES
(1, 'admin', '$2a$10$Fi5w9C3MP817jNG/SNxLvO7P0QZce7W.Y1Tek70w63JIm/N8bRXkK', 'Dr. Sandesh Admin', 'ADMIN'),
(1, 'reception', '$2a$10$Fi5w9C3MP817jNG/SNxLvO7P0QZce7W.Y1Tek70w63JIm/N8bRXkK', 'Priya FrontDesk', 'RECEPTION'),
(1, 'drsharma', '$2a$10$Fi5w9C3MP817jNG/SNxLvO7P0QZce7W.Y1Tek70w63JIm/N8bRXkK', 'Dr. Arjun Sharma', 'DOCTOR'),
(1, 'pharmacy', '$2a$10$Fi5w9C3MP817jNG/SNxLvO7P0QZce7W.Y1Tek70w63JIm/N8bRXkK', 'Rohan Pharmacist', 'PHARMACIST'),
(1, 'billing', '$2a$10$Fi5w9C3MP817jNG/SNxLvO7P0QZce7W.Y1Tek70w63JIm/N8bRXkK', 'Demo Billing Clerk', 'BILLING')
ON CONFLICT (username) DO NOTHING;

INSERT INTO doctors (branch_id, user_id, full_name, specialization, qualification, new_visit_fee, followup_fee, room_no) VALUES
(1, 3, 'Dr. Arjun Sharma', 'General Physician', 'MBBS, MD', 500.00, 300.00, 'OPD-1'),
(1, NULL, 'Dr. Neha Kulkarni', 'Paediatrician', 'MBBS, DCH', 600.00, 350.00, 'OPD-2')
ON CONFLICT DO NOTHING;

INSERT INTO medicines (branch_id, sku_code, name, category, batch_no, expiry_date, unit_price, stock_qty, reorder_level) VALUES
(1, 'MED-001', 'Paracetamol 650mg (Strip of 15)', 'Analgesic', 'B2601', '2027-12-31', 32.00, 120, 20),
(1, 'MED-002', 'Amoxicillin 500mg (Strip of 10)', 'Antibiotic', 'B2602', '2027-08-30', 95.00, 60, 15),
(1, 'MED-003', 'Pantoprazole 40mg (Strip of 15)', 'Antacid', 'B2603', '2028-03-15', 110.00, 8, 15)
ON CONFLICT (sku_code) DO NOTHING;

INSERT INTO beds (branch_id, ward_name, bed_number, daily_rate, status) VALUES
(1, 'General Ward', 'GEN-01', 1200.00, 'AVAILABLE'),
(1, 'General Ward', 'GEN-02', 1200.00, 'AVAILABLE'),
(1, 'Semi-Private', 'SP-01', 2500.00, 'AVAILABLE'),
(1, 'ICU', 'ICU-01', 5500.00, 'AVAILABLE')
ON CONFLICT DO NOTHING;