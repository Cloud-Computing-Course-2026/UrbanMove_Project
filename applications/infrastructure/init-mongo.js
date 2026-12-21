const telemetry = db.getSiblingDB('urbanmove_telemetry');
telemetry.createUser({
  user: 'telemetry',
  pwd: process.env.TELEMETRY_DB_PASSWORD,
  roles: [{role: 'readWrite', db: 'urbanmove_telemetry'}]
});
telemetry.measurements.createIndex({vehicleId: 1, observedAt: -1});
