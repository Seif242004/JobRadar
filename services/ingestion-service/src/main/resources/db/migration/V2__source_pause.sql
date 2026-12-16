-- A source an admin switched off from the Sources page. Kept apart from `enabled`, which
-- configuration owns and rewrites at every start, so the switch survives restarts and deploys.
alter table source add column paused boolean not null default false;
