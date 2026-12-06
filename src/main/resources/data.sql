MERGE INTO metric_definition (metric_code, display_name, domain_name, default_period, allowed_periods,
    allowed_dimensions, dimension_columns, unit_name, currency, allowed_roles, sql_template, max_rows, sensitive)
KEY(metric_code) VALUES
('gmv_daily', '日成交额', 'TRADE', 'DAY', 'DAY,WEEK', 'region,dept', 'region=region,dept=dept_id',
 'CNY', 'CNY', 'ANALYST,FINANCE',
 'SELECT {{select}} SUM(amount) AS metric_value FROM fact_order WHERE biz_date >= ? AND biz_date < ? AND dept_id = ? {{groupBy}}',
 1000, FALSE);

MERGE INTO metric_definition (metric_code, display_name, domain_name, default_period, allowed_periods,
    allowed_dimensions, dimension_columns, unit_name, currency, allowed_roles, sql_template, max_rows, sensitive)
KEY(metric_code) VALUES
('gmv_by_period', '周期成交额', 'TRADE', 'MONTH', 'DAY,WEEK,MONTH,YEAR', 'region,dept', 'region=region,dept=dept_id',
 'CNY', 'CNY', 'ANALYST,FINANCE',
 'SELECT {{select}} SUM(amount) AS metric_value FROM fact_order WHERE biz_date >= ? AND biz_date < ? AND dept_id = ? {{groupBy}}',
 1000, FALSE);

MERGE INTO metric_definition (metric_code, display_name, domain_name, default_period, allowed_periods,
    allowed_dimensions, dimension_columns, unit_name, currency, allowed_roles, sql_template, max_rows, sensitive)
KEY(metric_code) VALUES
('order_count', '订单数', 'TRADE', 'DAY', 'DAY,WEEK', 'region,dept', 'region=region,dept=dept_id',
 'COUNT', 'NONE', 'ANALYST,FINANCE,OPS',
 'SELECT {{select}} COUNT(*) AS metric_value FROM fact_order WHERE biz_date >= ? AND biz_date < ? AND dept_id = ? {{groupBy}}',
 1000, FALSE);

MERGE INTO metric_definition (metric_code, display_name, domain_name, default_period, allowed_periods,
    allowed_dimensions, dimension_columns, unit_name, currency, allowed_roles, sql_template, max_rows, sensitive)
KEY(metric_code) VALUES
('customer_order_detail', '订单明细', 'TRADE', 'DAY', 'DAY,WEEK', '', '',
 'CNY', 'CNY', 'ANALYST,FINANCE',
 'SELECT order_id, biz_date, amount, customer_phone, customer_id_no, customer_address FROM fact_order WHERE biz_date >= ? AND biz_date < ? AND dept_id = ? ORDER BY order_id',
 5000, TRUE);

MERGE INTO entity_directory (entity_name, entity_code, dept_id) KEY(entity_name, entity_code) VALUES
('华东区', 'EAST', 'EAST'),
('华东', 'EAST', 'EAST'),
('华南区', 'SOUTH', 'SOUTH'),
('事业部', 'EAST', 'EAST'),
('事业部', 'SOUTH', 'SOUTH'),
('事业部', 'WEST', 'WEST');

MERGE INTO redaction_policy (field_name, mask_type, visible_roles) KEY(field_name) VALUES
('customer_phone', 'PARTIAL', ''),
('customer_id_no', 'FULL', ''),
('customer_address', 'FULL', ''),
('amount', 'FULL', 'FINANCE');

MERGE INTO fact_order (order_id, dept_id, region, biz_date, amount, order_status,
    customer_phone, customer_id_no, customer_address) KEY(order_id) VALUES
('O1001', 'EAST', '华东', DATE '2026-12-05', 1280.00, 'CREATED', '13800001111', '310101199001011234', '上海市浦东新区世纪大道100号'),
('O1002', 'EAST', '华东', DATE '2026-12-05', 640.50, 'CREATED', '13900002222', '310101199202022345', '上海市徐汇区漕溪北路200号'),
('O1003', 'EAST', '华东', DATE '2026-12-05', 2560.00, 'SHIPPED', '13700003333', '310101198803033456', '杭州市西湖区文三路300号'),
('O1004', 'EAST', '华东', DATE '2026-12-04', 990.00, 'SHIPPED', '13600004444', '310101199504044567', '南京市鼓楼区中山路400号'),
('O1005', 'EAST', '华东', DATE '2026-12-04', 120.00, 'CREATED', '13500005555', '310101199705055678', '苏州市工业园区星湖街500号'),
('O1006', 'EAST', '华东', DATE '2026-12-03', 3000.00, 'SHIPPED', '13400006666', '310101198606066789', '上海市静安区南京西路600号'),
('O2001', 'SOUTH', '华南', DATE '2026-12-05', 880.00, 'CREATED', '13300007777', '440101199007077890', '广州市天河区体育西路700号'),
('O2002', 'SOUTH', '华南', DATE '2026-12-05', 460.00, 'SHIPPED', '13200008888', '440101199108088901', '深圳市南山区科技园800号'),
('O2003', 'SOUTH', '华南', DATE '2026-12-04', 1500.00, 'CREATED', '13100009999', '440101199209099012', '珠海市香洲区情侣路900号'),
('O3001', 'WEST', '西部', DATE '2026-12-05', 720.00, 'CREATED', '13000001010', '510101199310100123', '成都市武侯区天府大道1000号'),
('O3002', 'WEST', '西部', DATE '2026-12-04', 310.00, 'SHIPPED', '13000002020', '510101199411110234', '重庆市渝中区解放碑1100号');

INSERT INTO budget_account (account_key, balance, reserved, version)
SELECT 'EAST:ANALYST', 10000, 0, 0
WHERE NOT EXISTS (SELECT 1 FROM budget_account WHERE account_key = 'EAST:ANALYST');

INSERT INTO budget_account (account_key, balance, reserved, version)
SELECT 'EAST:FINANCE', 10000, 0, 0
WHERE NOT EXISTS (SELECT 1 FROM budget_account WHERE account_key = 'EAST:FINANCE');

INSERT INTO budget_account (account_key, balance, reserved, version)
SELECT 'EAST:OPS', 10000, 0, 0
WHERE NOT EXISTS (SELECT 1 FROM budget_account WHERE account_key = 'EAST:OPS');

INSERT INTO budget_account (account_key, balance, reserved, version)
SELECT 'SOUTH:ANALYST', 10000, 0, 0
WHERE NOT EXISTS (SELECT 1 FROM budget_account WHERE account_key = 'SOUTH:ANALYST');

INSERT INTO budget_account (account_key, balance, reserved, version)
SELECT 'BROKE:ANALYST', 0, 0, 0
WHERE NOT EXISTS (SELECT 1 FROM budget_account WHERE account_key = 'BROKE:ANALYST');
