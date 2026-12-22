ALTER TABLE test_cards ADD COLUMN assigned_tester_id uuid REFERENCES users(id);
CREATE INDEX test_cards_assigned_tester ON test_cards(assigned_tester_id);
