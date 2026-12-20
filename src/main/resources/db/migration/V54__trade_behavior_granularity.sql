-- V54: one trade-information record per bill behavior.
-- A bill behavior is identified by package number, subrange, behavior and
-- behavior sequence. Endorsement sequences are assigned when an endorsement is
-- accepted; historical rows fall back to their acceptance order in the service.

ALTER TABLE sim_endorsement ADD COLUMN behavior_seq VARCHAR(5);

CREATE INDEX idx_sim_endorsement_behavior_seq
    ON sim_endorsement (package_no, behavior_seq);

UPDATE sim_trade_info SET subrange = '0' WHERE subrange IS NULL;
UPDATE sim_trade_info SET bill_behavior_seq = '0' WHERE bill_behavior_seq IS NULL;

CREATE UNIQUE INDEX uk_sim_trade_info_behavior
    ON sim_trade_info (
        package_no, subrange, bill_behavior, bill_behavior_seq
    );
