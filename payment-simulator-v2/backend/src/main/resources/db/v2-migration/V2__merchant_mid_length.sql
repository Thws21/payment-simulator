-- V2 only. Keep existing MID values and transaction snapshots unchanged.
ALTER TABLE merchants DROP CONSTRAINT merchants_mid_check;
ALTER TABLE merchants ADD CONSTRAINT merchants_mid_check CHECK (mid ~ '^[ -~]{1,15}$');

-- Short and already padded values must not produce the same ISO DE42.
CREATE UNIQUE INDEX merchants_wire_mid_key ON merchants ((rpad(mid, 15, ' ')));
