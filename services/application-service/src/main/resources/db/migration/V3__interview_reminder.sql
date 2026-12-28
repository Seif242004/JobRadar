-- Which interview time the user was last reminded of, so each is announced once.
alter table application add column if not exists interview_reminded_for timestamptz;
