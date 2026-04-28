-- ══════════════════════════════════════════════════════════
-- Aviation Intelligence Platform – Seed Data
-- ══════════════════════════════════════════════════════════

-- ──────────────────────────────────────────────────────────
-- Major Airports
-- ──────────────────────────────────────────────────────────
INSERT INTO airports (iata_code, icao_code, name, city, country, latitude, longitude, altitude_m, timezone) VALUES
('ATL', 'KATL', 'Hartsfield–Jackson Atlanta International', 'Atlanta', 'United States', 33.6407, -84.4277, 313.0, 'America/New_York'),
('LAX', 'KLAX', 'Los Angeles International', 'Los Angeles', 'United States', 33.9425, -118.4081, 38.0, 'America/Los_Angeles'),
('ORD', 'KORD', 'O''Hare International', 'Chicago', 'United States', 41.9742, -87.9073, 205.0, 'America/Chicago'),
('DFW', 'KDFW', 'Dallas/Fort Worth International', 'Dallas', 'United States', 32.8998, -97.0403, 182.0, 'America/Chicago'),
('DEN', 'KDEN', 'Denver International', 'Denver', 'United States', 39.8561, -104.6737, 1655.0, 'America/Denver'),
('JFK', 'KJFK', 'John F. Kennedy International', 'New York', 'United States', 40.6413, -73.7781, 4.0, 'America/New_York'),
('SFO', 'KSFO', 'San Francisco International', 'San Francisco', 'United States', 37.6213, -122.3790, 4.0, 'America/Los_Angeles'),
('SEA', 'KSEA', 'Seattle–Tacoma International', 'Seattle', 'United States', 47.4502, -122.3088, 131.0, 'America/Los_Angeles'),
('LAS', 'KLAS', 'Harry Reid International', 'Las Vegas', 'United States', 36.0840, -115.1537, 664.0, 'America/Los_Angeles'),
('MCO', 'KMCO', 'Orlando International', 'Orlando', 'United States', 28.4294, -81.3089, 29.0, 'America/New_York'),
('LHR', 'EGLL', 'London Heathrow', 'London', 'United Kingdom', 51.4700, -0.4543, 25.0, 'Europe/London'),
('CDG', 'LFPG', 'Charles de Gaulle', 'Paris', 'France', 49.0097, 2.5479, 119.0, 'Europe/Paris'),
('AMS', 'EHAM', 'Amsterdam Schiphol', 'Amsterdam', 'Netherlands', 52.3105, 4.7683, -3.4, 'Europe/Amsterdam'),
('FRA', 'EDDF', 'Frankfurt Airport', 'Frankfurt', 'Germany', 50.0379, 8.5622, 111.0, 'Europe/Berlin'),
('MAD', 'LEMD', 'Adolfo Suárez Madrid–Barajas', 'Madrid', 'Spain', 40.4719, -3.5626, 610.0, 'Europe/Madrid'),
('DXB', 'OMDB', 'Dubai International', 'Dubai', 'UAE', 25.2532, 55.3657, 19.0, 'Asia/Dubai'),
('SIN', 'WSSS', 'Singapore Changi', 'Singapore', 'Singapore', 1.3644, 103.9915, 7.0, 'Asia/Singapore'),
('HKG', 'VHHH', 'Hong Kong International', 'Hong Kong', 'Hong Kong', 22.3080, 113.9185, 9.0, 'Asia/Hong_Kong'),
('NRT', 'RJAA', 'Narita International', 'Tokyo', 'Japan', 35.7647, 140.3864, 43.0, 'Asia/Tokyo'),
('ICN', 'RKSI', 'Incheon International', 'Seoul', 'South Korea', 37.4602, 126.4407, 7.0, 'Asia/Seoul'),
('SYD', 'YSSY', 'Sydney Kingsford Smith', 'Sydney', 'Australia', -33.9461, 151.1772, 6.0, 'Australia/Sydney'),
('DEL', 'VIDP', 'Indira Gandhi International', 'New Delhi', 'India', 28.5561, 77.1000, 228.0, 'Asia/Kolkata'),
('BOM', 'VABB', 'Chhatrapati Shivaji Maharaj International', 'Mumbai', 'India', 19.0896, 72.8656, 11.0, 'Asia/Kolkata'),
('GRU', 'SBGR', 'São Paulo/Guarulhos International', 'São Paulo', 'Brazil', -23.4356, -46.4731, 750.0, 'America/Sao_Paulo'),
('YYZ', 'CYYZ', 'Toronto Pearson International', 'Toronto', 'Canada', 43.6777, -79.6248, 173.0, 'America/Toronto')
ON CONFLICT (iata_code) DO NOTHING;

-- ──────────────────────────────────────────────────────────
-- Major Airlines
-- ──────────────────────────────────────────────────────────
INSERT INTO airlines (iata_code, icao_code, name, country, active) VALUES
('AA', 'AAL', 'American Airlines', 'United States', TRUE),
('UA', 'UAL', 'United Airlines', 'United States', TRUE),
('DL', 'DAL', 'Delta Air Lines', 'United States', TRUE),
('WN', 'SWA', 'Southwest Airlines', 'United States', TRUE),
('AS', 'ASA', 'Alaska Airlines', 'United States', TRUE),
('B6', 'JBU', 'JetBlue Airways', 'United States', TRUE),
('F9', 'FFT', 'Frontier Airlines', 'United States', TRUE),
('NK', 'NKS', 'Spirit Airlines', 'United States', TRUE),
('BA', 'BAW', 'British Airways', 'United Kingdom', TRUE),
('LH', 'DLH', 'Lufthansa', 'Germany', TRUE),
('AF', 'AFR', 'Air France', 'France', TRUE),
('KL', 'KLM', 'KLM Royal Dutch Airlines', 'Netherlands', TRUE),
('IB', 'IBE', 'Iberia', 'Spain', TRUE),
('EK', 'UAE', 'Emirates', 'UAE', TRUE),
('QR', 'QTR', 'Qatar Airways', 'Qatar', TRUE),
('EY', 'ETD', 'Etihad Airways', 'UAE', TRUE),
('SQ', 'SIA', 'Singapore Airlines', 'Singapore', TRUE),
('CX', 'CPA', 'Cathay Pacific', 'Hong Kong', TRUE),
('NH', 'ANA', 'All Nippon Airways', 'Japan', TRUE),
('JL', 'JAL', 'Japan Airlines', 'Japan', TRUE),
('KE', 'KAL', 'Korean Air', 'South Korea', TRUE),
('QF', 'QFA', 'Qantas', 'Australia', TRUE),
('AI', 'AIC', 'Air India', 'India', TRUE),
('LA', 'LAN', 'LATAM Airlines', 'Chile', TRUE),
('AC', 'ACA', 'Air Canada', 'Canada', TRUE)
ON CONFLICT (iata_code) DO NOTHING;

-- ──────────────────────────────────────────────────────────
-- Aircraft Types with Fuel Burn Data
-- ──────────────────────────────────────────────────────────
INSERT INTO aircraft_types (icao_type, manufacturer, model, engine_type, engine_count, fuel_burn_kgph, mtow_kg, range_km, cruise_speed_kmh) VALUES
('A320', 'Airbus', 'A320-200', 'turbofan', 2, 2580.0, 73500.0, 5700.0, 833.0),
('A321', 'Airbus', 'A321-200', 'turbofan', 2, 2910.0, 83000.0, 5930.0, 833.0),
('A319', 'Airbus', 'A319-100', 'turbofan', 2, 2380.0, 64000.0, 6600.0, 833.0),
('A330', 'Airbus', 'A330-200', 'turbofan', 2, 6300.0, 230000.0, 13400.0, 871.0),
('A350', 'Airbus', 'A350-900', 'turbofan', 2, 5800.0, 280000.0, 15000.0, 910.0),
('A380', 'Airbus', 'A380-800', 'turbofan', 4, 12600.0, 560000.0, 15200.0, 903.0),
('B737', 'Boeing', '737-800', 'turbofan', 2, 2600.0, 79016.0, 5765.0, 842.0),
('B738', 'Boeing', '737-800', 'turbofan', 2, 2600.0, 79016.0, 5765.0, 842.0),
('B739', 'Boeing', '737-900', 'turbofan', 2, 2700.0, 85139.0, 5083.0, 842.0),
('B744', 'Boeing', '747-400', 'turbofan', 4, 10200.0, 412775.0, 13450.0, 907.0),
('B748', 'Boeing', '747-800', 'turbofan', 4, 10800.0, 447696.0, 14815.0, 921.0),
('B752', 'Boeing', '757-200', 'turbofan', 2, 3850.0, 115665.0, 7250.0, 854.0),
('B763', 'Boeing', '767-300', 'turbofan', 2, 5500.0, 186880.0, 11093.0, 851.0),
('B772', 'Boeing', '777-200', 'turbofan', 2, 7550.0, 247208.0, 9700.0, 905.0),
('B773', 'Boeing', '777-300', 'turbofan', 2, 8400.0, 299370.0, 11121.0, 905.0),
('B77W', 'Boeing', '777-300ER', 'turbofan', 2, 8700.0, 352441.0, 13649.0, 905.0),
('B788', 'Boeing', '787-8', 'turbofan', 2, 5700.0, 227930.0, 13530.0, 903.0),
('B789', 'Boeing', '787-9', 'turbofan', 2, 6000.0, 254011.0, 14140.0, 903.0),
('E175', 'Embraer', 'E175', 'turbofan', 2, 1800.0, 37500.0, 3735.0, 870.0),
('E190', 'Embraer', 'E190', 'turbofan', 2, 2100.0, 47790.0, 4537.0, 870.0),
('CRJ9', 'Bombardier', 'CRJ-900', 'turbofan', 2, 1700.0, 36514.0, 2876.0, 870.0),
('DH8D', 'Bombardier', 'Dash 8 Q400', 'turboprop', 2, 900.0, 29574.0, 2040.0, 667.0),
('AT75', 'ATR', 'ATR 72-500', 'turboprop', 2, 650.0, 22350.0, 1528.0, 510.0)
ON CONFLICT (icao_type) DO NOTHING;
