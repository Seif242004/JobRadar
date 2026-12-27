-- The user's own notes on an application, and when the interview is.
alter table application add column if not exists notes text;
alter table application add column if not exists interview_at timestamptz;
