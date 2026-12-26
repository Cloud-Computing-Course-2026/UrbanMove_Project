-- Never infer a legacy holder from a vehicle id or an unverified caller.
ALTER TABLE assignments ADD COLUMN holder TEXT;
