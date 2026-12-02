CREATE TABLE department (
    id       BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    name     VARCHAR(100) NOT NULL UNIQUE,
    location VARCHAR(150)
);

CREATE TABLE category (
    id   BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    name VARCHAR(100) NOT NULL UNIQUE
);

CREATE TABLE hazard_class (
    id                  BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    name                VARCHAR(100) NOT NULL UNIQUE,
    required_level      VARCHAR(20)  NOT NULL,
    safety_instructions TEXT,
    CONSTRAINT chk_hazard_required_level CHECK (required_level IN ('BASIC', 'ADVANCED', 'SPECIALIST'))
);

CREATE TABLE equipment_model (
    id            BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    category_id   BIGINT       NOT NULL REFERENCES category (id),
    department_id BIGINT       NOT NULL REFERENCES department (id),
    hazard_class_id BIGINT     REFERENCES hazard_class (id),
    name          VARCHAR(150) NOT NULL,
    description   TEXT,
    is_consumable BOOLEAN      NOT NULL DEFAULT FALSE,
    specs         JSONB
);

CREATE TABLE equipment_item (
    id               BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    model_id         BIGINT       NOT NULL REFERENCES equipment_model (id) ON DELETE CASCADE,
    serial_number    VARCHAR(100) NOT NULL UNIQUE,
    inventory_number VARCHAR(100) NOT NULL UNIQUE,
    status           VARCHAR(20)  NOT NULL DEFAULT 'AVAILABLE',
    -- current physical condition of this particular unit (wear and tear),
    -- as opposed to equipment_model.specs, which describes the model's specification
    condition        VARCHAR(20)  NOT NULL DEFAULT 'GOOD',
    condition_details JSONB,
    CONSTRAINT chk_equipment_status
        CHECK (status IN ('AVAILABLE', 'IN_SERVICE', 'RETIRED')),
    CONSTRAINT chk_equipment_condition
        CHECK (condition IN ('NEW', 'GOOD', 'WORN', 'DAMAGED'))
);

CREATE TABLE app_user (
    id              BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    first_name      VARCHAR(80)  NOT NULL,
    last_name       VARCHAR(80)  NOT NULL,
    email           VARCHAR(150) NOT NULL UNIQUE,
    password_hash   VARCHAR(255) NOT NULL,
    role            VARCHAR(20)  NOT NULL DEFAULT 'USER',
    clearance_level VARCHAR(20)  NOT NULL DEFAULT 'BASIC',
    CONSTRAINT chk_user_role CHECK (role IN ('USER', 'ADMIN')),
    CONSTRAINT chk_user_clearance_level CHECK (clearance_level IN ('BASIC', 'ADVANCED', 'SPECIALIST'))
);

CREATE TABLE reservation (
    id          BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    user_id     BIGINT      NOT NULL REFERENCES app_user (id),
    item_id     BIGINT      NOT NULL REFERENCES equipment_item (id),
    start_date  DATE        NOT NULL,
    end_date    DATE        NOT NULL,
    status      VARCHAR(20) NOT NULL DEFAULT 'PENDING',
    created_at  TIMESTAMP   NOT NULL DEFAULT CURRENT_TIMESTAMP,
    issued_at   TIMESTAMP,
    returned_at TIMESTAMP,
    issue_note  TEXT,
    return_note TEXT,
    -- F10: long-term (semester / grant) reservation, only for employees (clearance_level >= ADVANCED);
    -- standard reservations are limited to 14 days, long-term ones to 180 days (checked in ReservationService)
    long_term   BOOLEAN     NOT NULL DEFAULT FALSE,
    purpose     TEXT,
    CONSTRAINT chk_reservation_dates CHECK (end_date >= start_date),
    CONSTRAINT chk_reservation_long_term_purpose CHECK (NOT long_term OR purpose IS NOT NULL),
    CONSTRAINT chk_reservation_status
        CHECK (status IN ('PENDING', 'APPROVED', 'ISSUED', 'RETURNED'))
);

CREATE TABLE reservation_archive (
    id          BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    original_id BIGINT      NOT NULL,
    user_id     BIGINT      NOT NULL REFERENCES app_user (id),
    item_id     BIGINT      NOT NULL REFERENCES equipment_item (id),
    start_date  DATE        NOT NULL,
    end_date    DATE        NOT NULL,
    final_status VARCHAR(20) NOT NULL,
    created_at  TIMESTAMP   NOT NULL,
    archived_at TIMESTAMP   NOT NULL DEFAULT CURRENT_TIMESTAMP,
    reason      TEXT,
    long_term   BOOLEAN     NOT NULL DEFAULT FALSE,
    purpose     TEXT,
    CONSTRAINT chk_archive_final_status
        CHECK (final_status IN ('CANCELLED', 'REJECTED'))
);

-- indexes for performance and foreign keys
CREATE INDEX idx_reservation_item_dates
    ON reservation (item_id, start_date, end_date, status);
CREATE INDEX idx_reservation_user ON reservation (user_id);
CREATE INDEX idx_equipment_item_model ON equipment_item (model_id);
CREATE INDEX idx_equipment_model_category ON equipment_model (category_id);
CREATE INDEX idx_equipment_model_department ON equipment_model (department_id);
CREATE INDEX idx_equipment_model_hazard_class ON equipment_model (hazard_class_id);
CREATE INDEX idx_reservation_archive_user ON reservation_archive (user_id);
CREATE INDEX idx_reservation_archive_item ON reservation_archive (item_id);

-- initial dictionary data
INSERT INTO department (name, location) VALUES 
    ('Faculty of Computer Science', 'Building A, Room 101'),
    ('Faculty of Physics', 'Building B, Room 204');

INSERT INTO category (name) VALUES 
    ('Laptops'), 
    ('Cameras'), 
    ('Projectors'),
    ('Lab Instruments');

INSERT INTO hazard_class (name, required_level, safety_instructions) VALUES
    ('Laser Equipment', 'ADVANCED', 'Eye protection required. Avoid direct eye exposure.'),
    ('High Voltage', 'SPECIALIST', 'Insulated gloves required. Authorized personnel only.');

-- initial users (password: 'password123')
INSERT INTO app_user (first_name, last_name, email, password_hash, role, clearance_level) VALUES
    ('Admin', 'User', 'admin@example.com', '$2a$12$BHIhTdm5Arn/LDYhQMa9K.h.0xoPIoJfwuZnY/NFa4kFrPgaXkfEi', 'ADMIN', 'SPECIALIST'),
    ('Jan', 'Kowalski', 'user@example.com', '$2a$12$BHIhTdm5Arn/LDYhQMa9K.h.0xoPIoJfwuZnY/NFa4kFrPgaXkfEi', 'USER', 'ADVANCED'),
    -- student: lowest clearance, cannot borrow specialist equipment nor make long-term reservations
    ('Anna', 'Nowak', 'student@example.com', '$2a$12$BHIhTdm5Arn/LDYhQMa9K.h.0xoPIoJfwuZnY/NFa4kFrPgaXkfEi', 'USER', 'BASIC');

-- initial equipment (models & items)
-- Equipment 1: Laptop
INSERT INTO equipment_model (category_id, department_id, hazard_class_id, name, description, is_consumable, specs) VALUES
    (1, 1, NULL, 'Dell XPS 15 9530', 'High-performance laptop for developers and researchers', FALSE, '{"ram": "32GB", "cpu": "Intel i7-13700H", "storage": "1TB SSD"}');

INSERT INTO equipment_item (model_id, serial_number, inventory_number, status, condition, condition_details) VALUES
    (1, 'SN-DELL-9530-001', 'INV-2024-0001', 'AVAILABLE', 'GOOD',
        '{"obudowa": "lekkie rysy na pokrywie", "bateria": "87% pojemnosci", "ekran": "bez uszkodzen"}'),
    (1, 'SN-DELL-9530-002', 'INV-2024-0003', 'AVAILABLE', 'NEW',
        '{"obudowa": "bez uszkodzen", "bateria": "100% pojemnosci"}');

-- Equipment 2: Laboratory Laser
INSERT INTO equipment_model (category_id, department_id, hazard_class_id, name, description, is_consumable, specs) VALUES
    (4, 2, 1, 'Helium-Neon Research Laser 632.8nm', 'Precision optical laboratory laser for interferometry and optics labs', FALSE, '{"wavelength": "632.8nm", "power": "5mW", "beam_diameter": "0.8mm"}');

INSERT INTO equipment_item (model_id, serial_number, inventory_number, status, condition, condition_details) VALUES
    (2, 'SN-HENE-LSR-882', 'INV-2024-0002', 'AVAILABLE', 'WORN',
        '{"zrodlo": "ok. 6000 h pracy", "obudowa": "otarcia przy mocowaniu"}');

-- Equipment 3: specialist equipment (F9) - requires SPECIALIST clearance (hazard class 'High Voltage')
INSERT INTO equipment_model (category_id, department_id, hazard_class_id, name, description, is_consumable, specs) VALUES
    (4, 2, 2, 'High Voltage Power Supply 30 kV', 'Laboratory high voltage DC power supply for discharge and plasma experiments', FALSE, '{"max_voltage": "30kV", "max_current": "10mA", "polarity": "positive"}');

INSERT INTO equipment_item (model_id, serial_number, inventory_number, status, condition, condition_details) VALUES
    (3, 'SN-HVPS-30K-001', 'INV-2024-0004', 'AVAILABLE', 'GOOD',
        '{"obudowa": "bez uszkodzen", "przewody": "komplet, atest 2026"}');

-- Demo loans for the overdue returns report (F11). Dates are relative to the day the database is created,
-- so after every reset (docker compose down -v) there is one overdue loan and one loan in progress.
-- Jan: laptop INV-2024-0001 issued 12 days ago, should have been returned 5 days ago -> overdue
INSERT INTO reservation (user_id, item_id, start_date, end_date, status, created_at, issued_at, issue_note) VALUES
    (2, 1, CURRENT_DATE - 12, CURRENT_DATE - 5, 'ISSUED',
        CURRENT_TIMESTAMP - INTERVAL '14 days', CURRENT_TIMESTAMP - INTERVAL '12 days', 'Wydano z ladowarka');
-- Anna: laptop INV-2024-0003 issued 2 days ago, to be returned in 3 days -> not overdue yet
INSERT INTO reservation (user_id, item_id, start_date, end_date, status, created_at, issued_at, issue_note) VALUES
    (3, 2, CURRENT_DATE - 2, CURRENT_DATE + 3, 'ISSUED',
        CURRENT_TIMESTAMP - INTERVAL '4 days', CURRENT_TIMESTAMP - INTERVAL '2 days', 'Wydano z torba');

INSERT INTO equipment_model (category_id, department_id, hazard_class_id, name, description, is_consumable, specs) VALUES
    -- Laptops
    (1, 1, NULL, 'Lenovo ThinkPad T14 Gen 4', 'Business laptop for students and staff', FALSE,
        '{"ram": "16GB", "cpu": "AMD Ryzen 7 PRO 7840U", "storage": "512GB SSD"}'),
    (1, 1, NULL, 'Apple MacBook Pro 14 M3', 'Laptop for video editing and mobile development', FALSE,
        '{"ram": "18GB", "cpu": "Apple M3 Pro", "storage": "512GB SSD"}'),
    (1, 1, NULL, 'HP ZBook Fury 16 G10', 'Mobile workstation for simulations and machine learning', FALSE,
        '{"ram": "64GB", "cpu": "Intel i9-13950HX", "gpu": "NVIDIA RTX 3500 Ada", "storage": "2TB SSD"}'),
    -- Cameras
    (2, 1, NULL, 'Canon EOS R6 Mark II', 'Full-frame mirrorless camera', FALSE,
        '{"sensor": "24.2MP full frame", "video": "4K 60fps", "mount": "RF"}'),
    (2, 1, NULL, 'Sony Alpha A7 IV', 'Hybrid full-frame camera for photo and video', FALSE,
        '{"sensor": "33MP full frame", "video": "4K 60fps", "mount": "E"}'),
    -- Projectors
    (3, 1, NULL, 'Epson EB-L200F', 'Laser projector for lecture halls', FALSE,
        '{"brightness": "4500 lm", "resolution": "1920x1080", "light_source": "laser"}'),
    (3, 1, NULL, 'BenQ MH733', 'Portable projector for seminars', FALSE,
        '{"brightness": "4000 lm", "resolution": "1920x1080", "light_source": "lamp"}'),
    -- Lab instruments
    (4, 2, NULL, 'Rigol DS1054Z Oscilloscope', '4-channel digital oscilloscope for electronics labs', FALSE,
        '{"bandwidth": "50MHz", "channels": 4, "sample_rate": "1GSa/s"}'),
    (4, 2, NULL, 'Fluke 87V Multimeter', 'Industrial true-RMS digital multimeter', FALSE,
        '{"type": "true RMS", "max_voltage": "1000V", "max_current": "10A"}'),
    (4, 2, 1, 'Diode Laser 405nm 100mW', 'Violet diode laser for fluorescence and optics experiments', FALSE,
        '{"wavelength": "405nm", "power": "100mW", "beam_diameter": "2mm"}'),
    (4, 2, 1, 'Nd:YAG Laser 1064nm', 'Pulsed solid-state laser for spectroscopy', FALSE,
        '{"wavelength": "1064nm", "pulse_energy": "50mJ", "repetition_rate": "10Hz"}'),
    (4, 2, 2, 'High Voltage Probe 40 kV', 'Passive probe for measuring high voltage', FALSE,
        '{"max_voltage": "40kV", "division_ratio": "1000:1", "bandwidth": "75MHz"}');

-- items: number of units per model; serial/inventory numbers are generated,
-- condition and status are varied so the data covers all cases
WITH src AS (
    SELECT m.id AS model_id, v.prefix, g.n
    FROM (VALUES
        ('Lenovo ThinkPad T14 Gen 4',      'LNV-T14',      3),
        ('Apple MacBook Pro 14 M3',        'MBP14',        2),
        ('HP ZBook Fury 16 G10',           'ZBK16',        2),
        ('Canon EOS R6 Mark II',           'CAN-R6M2',     3),
        ('Sony Alpha A7 IV',               'SNY-A7IV',     2),
        ('Epson EB-L200F',                 'EPS-L200F',    2),
        ('BenQ MH733',                     'BNQ-MH733',    2),
        ('Rigol DS1054Z Oscilloscope',     'RGL-DS1054Z',  3),
        ('Fluke 87V Multimeter',           'FLK-87V',      3),
        ('Diode Laser 405nm 100mW',        'DLS-405',      2),
        ('Nd:YAG Laser 1064nm',            'NDY-1064',     2),
        ('High Voltage Probe 40 kV',       'HVP-40K',      2)
    ) AS v(model_name, prefix, cnt)
    JOIN equipment_model m ON m.name = v.model_name
    CROSS JOIN LATERAL generate_series(1, v.cnt) AS g(n)
),
numbered AS (
    SELECT model_id, prefix, n,
           row_number() OVER (ORDER BY model_id, n) AS rn,
           CASE (model_id + n) % 5
               WHEN 0 THEN 'DAMAGED'
               WHEN 1 THEN 'NEW'
               WHEN 4 THEN 'WORN'
               ELSE 'GOOD'
           END AS cond
    FROM src
)
INSERT INTO equipment_item (model_id, serial_number, inventory_number, status, condition, condition_details)
SELECT model_id,
       'SN-' || prefix || '-' || lpad(n::text, 3, '0'),
       'INV-2025-' || lpad(rn::text, 4, '0'),
       CASE WHEN cond = 'DAMAGED' THEN 'IN_SERVICE' ELSE 'AVAILABLE' END,
       cond,
       CASE cond
           WHEN 'NEW'     THEN '{"obudowa": "bez uszkodzen", "uwagi": "fabrycznie nowy"}'::jsonb
           WHEN 'GOOD'    THEN '{"obudowa": "drobne slady uzytkowania", "uwagi": "pelna sprawnosc"}'::jsonb
           WHEN 'WORN'    THEN '{"obudowa": "widoczne otarcia", "uwagi": "sprawny, wymaga kontroli"}'::jsonb
           ELSE                '{"obudowa": "uszkodzona", "uwagi": "oczekuje na serwis"}'::jsonb
       END
FROM numbered;
