CREATE TABLE sim_achievement_profile (
    id BIGINT NOT NULL PRIMARY KEY,
    client_ip VARCHAR(45) NOT NULL,
    first_seen_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    last_seen_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uk_sim_achievement_profile_ip UNIQUE (client_ip)
);

CREATE TABLE sim_achievement_badge (
    id BIGINT NOT NULL PRIMARY KEY,
    profile_id BIGINT NOT NULL,
    badge_id VARCHAR(64) NOT NULL,
    unlocked_at TIMESTAMP(6) NOT NULL,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uk_sim_achievement_badge UNIQUE (profile_id, badge_id),
    CONSTRAINT fk_sim_achievement_badge_profile
        FOREIGN KEY (profile_id) REFERENCES sim_achievement_profile (id)
        ON DELETE CASCADE
);

CREATE INDEX idx_sim_achievement_badge_profile
    ON sim_achievement_badge (profile_id, badge_id);
