-- When the user was told that a job they saved closes soon, so they are told once.
alter table match add column if not exists closing_reminder_at timestamptz;
