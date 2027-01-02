-- Zonas de la demo, con los mismos UUID y nombres que la demo de Viajes. No es una migración: se ejecuta a mano
-- (ver README) y nunca llega a un entorno real por arrancar el servicio.
-- Se puede repetir: una zona que ya existe no se toca. Si otra zona usa uno de los nombres, falla sin insertar nada.
-- Rectángulos aproximados, en [longitud, latitud]. La zona restringida está dentro de Las Canteras para enseñar que,
-- si dos zonas se solapan, gana la que prohíbe aparcar.
INSERT INTO zones (id, name, active, parking_allowed, geofence) VALUES
('00000000-0000-0000-0000-000000000001', 'Triana', TRUE, TRUE,
 '{"type":"Polygon","coordinates":[[[-15.420,28.100],[-15.410,28.100],[-15.410,28.112],[-15.420,28.112],[-15.420,28.100]]]}'),
('00000000-0000-0000-0000-000000000002', 'Las Canteras', TRUE, TRUE,
 '{"type":"Polygon","coordinates":[[[-15.450,28.128],[-15.428,28.128],[-15.428,28.148],[-15.450,28.148],[-15.450,28.128]]]}'),
('00000000-0000-0000-0000-000000000003', 'Zona restringida', TRUE, FALSE,
 '{"type":"Polygon","coordinates":[[[-15.445,28.130],[-15.440,28.130],[-15.440,28.135],[-15.445,28.135],[-15.445,28.130]]]}')
ON CONFLICT (id) DO NOTHING;
