-- Clinic Appointment System - SQLite schema (Iteration III)
-- Dates are ISO text 'YYYY-MM-DD', times 'HH:MM', so text comparison = time order.
-- Every statement is idempotent: the schema is applied each time the database is opened.

CREATE TABLE IF NOT EXISTS professional (
    id          TEXT PRIMARY KEY,
    first_name  TEXT NOT NULL,
    last_name   TEXT NOT NULL,
    title       TEXT NOT NULL,
    specialty   TEXT NOT NULL
);

CREATE TABLE IF NOT EXISTS availability_slot (
    id              INTEGER PRIMARY KEY,
    professional_id TEXT    NOT NULL REFERENCES professional(id),
    slot_date       TEXT    NOT NULL,
    start_time      TEXT    NOT NULL,
    end_time        TEXT    NOT NULL,
    status          TEXT    NOT NULL CHECK (status IN ('OPEN', 'BOOKED')),
    CHECK (start_time < end_time),
    UNIQUE (professional_id, slot_date, start_time)
);

CREATE TABLE IF NOT EXISTS patient (
    id          INTEGER PRIMARY KEY,
    first_name  TEXT NOT NULL,
    last_name   TEXT NOT NULL,
    telephone   TEXT NOT NULL,
    ramq_no     TEXT UNIQUE,          -- optional; NULLs do not collide
    insurance   TEXT
);

CREATE TABLE IF NOT EXISTS resource (
    name      TEXT PRIMARY KEY,
    kind      TEXT    NOT NULL CHECK (kind IN ('ROOM', 'EQUIPMENT', 'ROLE')),
    capacity  INTEGER NOT NULL CHECK (capacity >= 1)
);

CREATE TABLE IF NOT EXISTS medical_service (
    name  TEXT PRIMARY KEY
);

-- association table: MedicalService *--* Resource with a quantity
CREATE TABLE IF NOT EXISTS resource_requirement (
    service_name   TEXT    NOT NULL REFERENCES medical_service(name),
    resource_name  TEXT    NOT NULL REFERENCES resource(name),
    quantity       INTEGER NOT NULL CHECK (quantity >= 1),
    PRIMARY KEY (service_name, resource_name)
);

CREATE TABLE IF NOT EXISTS appointment (
    id            INTEGER PRIMARY KEY,
    channel       TEXT    NOT NULL CHECK (channel IN ('WALK_IN', 'PHONE')),
    status        TEXT    NOT NULL CHECK (status IN ('BOOKED', 'CANCELLED')),
    patient_id    INTEGER NOT NULL REFERENCES patient(id),
    slot_id       INTEGER NOT NULL REFERENCES availability_slot(id),
    service_name  TEXT    NOT NULL REFERENCES medical_service(name)
);

-- Iteration III: optional referral, dependent on its appointment.
CREATE TABLE IF NOT EXISTS appointment_referral (
    appointment_id INTEGER PRIMARY KEY REFERENCES appointment(id) ON DELETE CASCADE,
    type TEXT NOT NULL CHECK (length(trim(type)) > 0),
    referring_professional TEXT NOT NULL CHECK (length(trim(referring_professional)) > 0),
    requested_specialty TEXT,
    requested_professional TEXT,
    CHECK (coalesce(length(trim(requested_specialty)),0) > 0 OR coalesce(length(trim(requested_professional)),0) > 0)
);

-- a slot holds at most one BOOKED appointment (cancelled ones may share it)
CREATE UNIQUE INDEX IF NOT EXISTS ux_appointment_booked_slot
    ON appointment(slot_id) WHERE status = 'BOOKED';

-- dependent of appointment: deleted with it / replaced when it is rescheduled
CREATE TABLE IF NOT EXISTS resource_allocation (
    id              INTEGER PRIMARY KEY AUTOINCREMENT,
    appointment_id  INTEGER NOT NULL REFERENCES appointment(id) ON DELETE CASCADE,
    resource_name   TEXT    NOT NULL REFERENCES resource(name),
    quantity        INTEGER NOT NULL CHECK (quantity >= 1),
    alloc_date      TEXT    NOT NULL,
    start_time      TEXT    NOT NULL,
    end_time        TEXT    NOT NULL,
    CHECK (start_time < end_time)
);
