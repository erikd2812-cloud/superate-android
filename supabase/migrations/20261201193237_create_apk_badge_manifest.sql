create table if not exists public.app_badge_manifest (
  specialty_code text primary key,
  sha256 text not null check (sha256 ~ '^[a-f0-9]{64}$'),
  catalog_version bigint not null check (catalog_version > 0),
  updated_at timestamptz not null default now()
);

alter table public.app_badge_manifest enable row level security;
revoke all on table public.app_badge_manifest from anon, authenticated;
grant select on table public.app_badge_manifest to service_role;
