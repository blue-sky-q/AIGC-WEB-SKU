CREATE TABLE IF NOT EXISTS asset (
 id varchar(36) PRIMARY KEY, tenant varchar(50) NOT NULL, room varchar(36),
 mime varchar(20) NOT NULL, pixels LONGBLOB NOT NULL
);
CREATE TABLE IF NOT EXISTS product (
 id varchar(36) PRIMARY KEY, tenant varchar(50) NOT NULL, code varchar(40) NOT NULL,
 title varchar(80), category varchar(30), spec varchar(100), image varchar(36), revision int DEFAULT 1,
 UNIQUE(tenant,code)
);
CREATE TABLE IF NOT EXISTS project (
 id varchar(36) PRIMARY KEY, tenant varchar(50) NOT NULL, building varchar(100), title varchar(80), owner varchar(60)
);
CREATE TABLE IF NOT EXISTS room (
 id varchar(36) PRIMARY KEY, project_id varchar(36) NOT NULL, title varchar(50), photo varchar(36),
 draft varchar(36), adopted varchar(36)
);
CREATE TABLE IF NOT EXISTS ai_render_task (
 id varchar(36) PRIMARY KEY, tenant varchar(50) NOT NULL, project_id varchar(36) NOT NULL,
 room_id varchar(36) NOT NULL, sku_id varchar(36) NOT NULL, sku_version int,
 photo varchar(36), placement_json MEDIUMTEXT, provider varchar(20), model_name varchar(100),
 prompt_version varchar(20), output_asset varchar(36), status varchar(20),
 created_by varchar(60), created_at bigint, duration_ms bigint, estimated_cost decimal(12,4),
 retry_count int, parent_id varchar(36), request_key varchar(80), note varchar(300),
 reviewer varchar(60), reviewed_at bigint, UNIQUE(tenant,created_by,request_key)
);
CREATE TABLE IF NOT EXISTS quota_lock (tenant varchar(50) PRIMARY KEY);
CREATE TABLE IF NOT EXISTS product_view (
 product_id varchar(36) NOT NULL, tenant varchar(50) NOT NULL,
 yaw int NOT NULL, pitch int NOT NULL, image varchar(36) NOT NULL,
 PRIMARY KEY(product_id, yaw, pitch)
);
