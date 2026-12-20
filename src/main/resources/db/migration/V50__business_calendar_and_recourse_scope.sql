-- V50: business calendar and bill recourse scope.
-- Business calendar stores CCM.001 holiday marks for DVP/FOP time-window checks.
CREATE TABLE sim_business_calendar (
    calendar_date DATE NOT NULL,
    holiday_flag VARCHAR(1) NOT NULL,
    updated_at TIMESTAMP NOT NULL,
    CONSTRAINT pk_sim_business_calendar PRIMARY KEY (calendar_date)
);

-- RecRange: OP01 means the bill can only be recourse against the acceptor and
-- its guarantors; NULL/empty means the default full recourse scope.
ALTER TABLE sim_bill ADD COLUMN recourse_scope VARCHAR(8);
