INSERT INTO sim_file_definition (
    file_type, file_name_prefix, file_extension, format_version,
    specification_ref, display_name, required_flag, sort_order, enabled
) VALUES
    ('ACCEPTED_MATURITY_HISTORY', 'CDTRANSDTL_DATA', '.tar', '1.0',
     '10-7', '承兑到期票据历史行为文件', 1, 60, 1);
