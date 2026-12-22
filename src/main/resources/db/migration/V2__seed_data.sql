-- Unified Service Scheduler — deterministic demo seed data.
-- Fixed numeric ids so demo requests are easy to run (dealershipId=1, serviceId=1..3, vehicleId=1..2).

-- 1 dealership: London local time, open 08:00–18:00.
INSERT INTO dealerships (id, name, timezone, open_time, close_time)
VALUES (1, 'Keyloop Motors London', 'Europe/London', TIME '08:00', TIME '18:00');

-- 3 service types.
INSERT INTO services (id, dealership_id, name, duration_minutes)
VALUES (1, 1, 'Oil Change', 30),
       (2, 1, 'Brake Inspection', 60),
       (3, 1, 'EV Battery Check', 45);

-- 2 bays: one standard, one EV-capable.
INSERT INTO service_bays (id, dealership_id, name, supports_ev, active)
VALUES (1, 1, 'Bay 1 - Standard', FALSE, TRUE),
       (2, 1, 'Bay 2 - EV', TRUE, TRUE);

-- 2 technicians with different skill sets.
INSERT INTO technicians (id, dealership_id, name, active)
VALUES (1, 1, 'Alice Nguyen', TRUE),
       (2, 1, 'Bob Patel', TRUE);

-- Alice: Oil Change + Brake Inspection. Bob: Oil Change + EV Battery Check.
INSERT INTO technician_services (technician_id, service_id)
VALUES (1, 1),
       (1, 2),
       (2, 1),
       (2, 3);

-- 2 customer vehicles (one ICE, one EV).
INSERT INTO vehicles (id, dealership_id, make, model, model_year, vin, customer_name, customer_contact)
VALUES (1, 1, 'Toyota', 'Corolla', 2019, 'JTDBR32E9K0123456', 'John Smith', 'john.smith@example.com'),
       (2, 1, 'Tesla', 'Model 3', 2023, '5YJ3E1EA1PF123456', 'Jane Doe', 'jane.doe@example.com');

-- Identity columns were populated with explicit ids above; advance the sequences past the seeded max.
SELECT setval(pg_get_serial_sequence('dealerships', 'id'), (SELECT MAX(id) FROM dealerships));
SELECT setval(pg_get_serial_sequence('services', 'id'), (SELECT MAX(id) FROM services));
SELECT setval(pg_get_serial_sequence('service_bays', 'id'), (SELECT MAX(id) FROM service_bays));
SELECT setval(pg_get_serial_sequence('technicians', 'id'), (SELECT MAX(id) FROM technicians));
SELECT setval(pg_get_serial_sequence('vehicles', 'id'), (SELECT MAX(id) FROM vehicles));
