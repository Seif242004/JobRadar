-- The kinds of work a person looks for: TECH, FINANCE, BUSINESS, MECHATRONICS. Empty means tech, which is what
-- every account looked for before this column existed, so existing accounts see no change until they choose.
alter table preferences add column fields text[] not null default '{}';
