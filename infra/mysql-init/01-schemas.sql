-- Runs once, on first start of an empty data volume.
CREATE DATABASE IF NOT EXISTS sn_core     CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
CREATE DATABASE IF NOT EXISTS sn_business CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
CREATE DATABASE IF NOT EXISTS sn_group    CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
-- The app user (created by the image from MYSQL_USER) gets full rights on the three schemas only.
GRANT ALL PRIVILEGES ON sn_core.*     TO 'sn_app'@'%';
GRANT ALL PRIVILEGES ON sn_business.* TO 'sn_app'@'%';
GRANT ALL PRIVILEGES ON sn_group.*    TO 'sn_app'@'%';
FLUSH PRIVILEGES;
