-- When the person agreed that their CV lines may be read by the AI model; null means they have not. Nobody was
-- asked before this column existed, so every account starts without it.
alter table preferences add column ai_consent_at timestamptz;
