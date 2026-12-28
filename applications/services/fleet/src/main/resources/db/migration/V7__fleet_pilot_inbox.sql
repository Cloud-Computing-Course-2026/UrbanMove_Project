CREATE TABLE fleet_pilot_inbox (
    source text NOT NULL,
    id uuid NOT NULL,
    PRIMARY KEY (source, id)
);
