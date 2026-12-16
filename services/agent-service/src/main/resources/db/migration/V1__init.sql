-- agent-service: copilot conversations, their messages, and a trace of every agent run and step.

create table conversation (
    id         uuid        primary key,
    user_id    uuid        not null,
    title      text        not null,
    mode       text        not null check (mode in ('GENERAL', 'CV_BUILDER')),
    created_at timestamptz not null,
    updated_at timestamptz not null
);

-- Keyset pagination of a user's conversations, most recently active first.
create index conversation_user_updated_idx on conversation (user_id, updated_at desc, id desc);

create table agent_run (
    id              uuid          primary key,
    conversation_id uuid          not null references conversation (id) on delete cascade,
    user_id         uuid          not null,
    prompt_version  text          not null,
    model           text,
    provider        text,
    steps           int           not null default 0,
    input_tokens    int           not null default 0,
    output_tokens   int           not null default 0,
    cost_usd        numeric(12,6) not null default 0,
    status          text          not null
        check (status in ('RUNNING', 'COMPLETED', 'MAX_STEPS', 'BUDGET_EXCEEDED', 'CANCELLED', 'FAILED')),
    error           text,
    started_at      timestamptz   not null,
    finished_at     timestamptz
);

create index agent_run_conversation_idx on agent_run (conversation_id, started_at desc);
create index agent_run_user_idx on agent_run (user_id);

-- One row per chat message. Assistant messages may carry tool calls; tool messages answer one call
-- (tool_call_id) and keep both what the model saw (content) and what the UI renders (tool_result).
create table message (
    id              uuid        primary key,
    conversation_id uuid        not null references conversation (id) on delete cascade,
    run_id          uuid        references agent_run (id) on delete set null,
    role            text        not null check (role in ('USER', 'ASSISTANT', 'TOOL')),
    content         text        not null default '',
    tool_calls      jsonb       not null default '[]'::jsonb,   -- [{id, name, arguments}]
    tool_call_id    text,
    tool_name       text,
    tool_result     jsonb,                                       -- {ok, summary, result}
    created_at      timestamptz not null
);

create index message_conversation_idx on message (conversation_id, created_at, id);

-- Every model call and tool call of a run, for replay and debugging. Payloads are truncated.
create table agent_step (
    id         uuid        primary key,
    run_id     uuid        not null references agent_run (id) on delete cascade,
    idx        int         not null,
    kind       text        not null check (kind in ('LLM', 'TOOL')),
    name       text        not null,
    input      jsonb       not null default '{}'::jsonb,
    output     jsonb,
    latency_ms int         not null,
    error      text,
    created_at timestamptz not null,
    unique (run_id, idx)
);

-- Kafka idempotency (IdempotentConsumer).
create table processed_event (
    event_id     uuid        primary key,
    processed_at timestamptz not null default now()
);
