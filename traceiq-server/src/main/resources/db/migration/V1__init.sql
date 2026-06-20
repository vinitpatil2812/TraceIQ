CREATE TABLE IF NOT EXISTS incident_details (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  fingerprint CHAR(64) NOT NULL,
  service VARCHAR(120) NOT NULL,
  environment VARCHAR(20) NOT NULL,
  exception_class VARCHAR(300),
  ai_summary TEXT,
  root_cause VARCHAR(1000),
  suggested_fix VARCHAR(1000),
  severity VARCHAR(10),
  business_flow VARCHAR(300),
  suspect_method_key VARCHAR(700),
  execution_path_json MEDIUMTEXT,
  hit_count INT NOT NULL DEFAULT 1,
  first_seen TIMESTAMP NOT NULL,
  last_seen TIMESTAMP NOT NULL,
  status VARCHAR(20) NOT NULL DEFAULT 'OPEN',
  UNIQUE KEY uq_fp_window (fingerprint, first_seen),
  KEY idx_fp_lastseen (fingerprint, last_seen),
  KEY idx_filters (service, environment, severity, status)
);

CREATE TABLE IF NOT EXISTS traces (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  trace_id VARCHAR(64) NOT NULL UNIQUE,
  incident_id BIGINT NOT NULL,
  user_id VARCHAR(120),
  endpoint VARCHAR(400),
  http_method VARCHAR(10),
  duration_ms BIGINT,
  s3_path VARCHAR(600) NOT NULL,
  error_at TIMESTAMP NOT NULL,
  KEY idx_incident (incident_id),
  CONSTRAINT fk_trace_incident FOREIGN KEY (incident_id) REFERENCES incident_details(id)
);
