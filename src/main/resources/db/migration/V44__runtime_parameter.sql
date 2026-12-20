-- 运行参数落库：参数配置页和自动任务开关不再写运行目录下的 properties 文件。
-- 参数键沿用原 properties 键名（如 inbound.validation.requireLogin），值为字符串。
-- 表保持键值结构，新增参数不需要再加列；旧文件由应用启动时一次性导入后再改名。
CREATE TABLE sim_runtime_parameter (
    param_key VARCHAR(100) PRIMARY KEY,
    param_value VARCHAR(500) NOT NULL,
    updated_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP
);
