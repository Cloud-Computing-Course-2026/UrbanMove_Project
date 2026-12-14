const telemetry = db.getSiblingDB('urbanmove_telemetry');
telemetry.createUser({
  user: 'telemetry',
  pwd: process.env.TELEMETRY_DB_PASSWORD || 'telemetry-local-dev',
  roles: [{role: 'readWrite', db: 'urbanmove_telemetry'}]
});
telemetry.measurements.createIndex({vehicleId: 1, observedAt: -1});
