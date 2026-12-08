CREATE TABLE IF NOT EXISTS daily_active_devices (
  day TEXT NOT NULL,
  device_uid TEXT NOT NULL,
  first_seen_at INTEGER NOT NULL,
  last_seen_at INTEGER NOT NULL,
  app_version TEXT NOT NULL,
  version_code INTEGER NOT NULL,
  android_release TEXT NOT NULL,
  brand TEXT NOT NULL,
  model TEXT NOT NULL,
  PRIMARY KEY (day, device_uid)
);

CREATE INDEX IF NOT EXISTS idx_daily_active_devices_day
  ON daily_active_devices(day);

CREATE INDEX IF NOT EXISTS idx_daily_active_devices_device
  ON daily_active_devices(device_uid, day DESC);
