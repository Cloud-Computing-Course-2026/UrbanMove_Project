ALTER TABLE inventory_changes DROP CONSTRAINT inventory_changes_action_check;
ALTER TABLE inventory_changes ADD CONSTRAINT inventory_changes_action_check
    CHECK (action IN ('EDIT', 'RETIRE', 'WITHDRAW', 'RETURN'));

-- A closed order stays reserved. Its actor, reason and response live in inventory_changes.
CREATE TABLE withdrawal_orders (
    work_order_id UUID PRIMARY KEY,
    vehicle_id UUID NOT NULL REFERENCES assets(id)
);

-- Refuse ambiguous legacy ownership instead of silently choosing a vehicle.
INSERT INTO withdrawal_orders(work_order_id, vehicle_id)
    SELECT work_order_id, id FROM assets WHERE work_order_id IS NOT NULL;
