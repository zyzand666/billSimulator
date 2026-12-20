-- 到期自动提示付款没有 NES.011.001 申请报文，付款记录允许申请报文实例为空。
ALTER TABLE sim_payment
    ALTER COLUMN application_message_instance_id DROP NOT NULL;
