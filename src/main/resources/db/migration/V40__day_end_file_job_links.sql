CREATE TABLE sim_day_end_file_job (
    run_id BIGINT NOT NULL,
    file_job_id BIGINT NOT NULL,
    CONSTRAINT pk_sim_day_end_file_job PRIMARY KEY (run_id, file_job_id),
    CONSTRAINT fk_sim_day_end_file_run FOREIGN KEY (run_id) REFERENCES sim_day_end_run (id) ON DELETE CASCADE,
    CONSTRAINT fk_sim_day_end_file_job FOREIGN KEY (file_job_id) REFERENCES sim_file_job (id)
);
