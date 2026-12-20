-- 保存 MEM.002/MEM.005 的 AltrnTp，生成后续通知时不再固定为 AT02。
ALTER TABLE sim_branch_participant
    ADD COLUMN change_type VARCHAR(8);
