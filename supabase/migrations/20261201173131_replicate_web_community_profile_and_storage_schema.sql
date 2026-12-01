-- Mirrors the user-facing Web data structures needed by the native APK dev backend.
-- Production data is never inserted by this migration; the data snapshot is loaded separately.
create table if not exists public.community_messages (
  id bigint generated always as identity primary key,
  author_user_id uuid not null references auth.users(id) on delete cascade,
  author_username text not null,
  author_is_admin boolean not null default false,
  body text,
  reply_to_id bigint references public.community_messages(id) on delete set null,
  is_announcement boolean not null default false,
  pinned_at timestamptz,
  created_at timestamptz not null default now(),
  edited_at timestamptz,
  deleted_at timestamptz,
  deleted_by uuid references auth.users(id) on delete set null
);
create table if not exists public.community_chat_reads (
  user_id uuid primary key references auth.users(id) on delete cascade,
  last_read_at timestamptz not null default now()
);
create table if not exists public.community_chat_restrictions (
  user_id uuid primary key references auth.users(id) on delete cascade,
  muted_until timestamptz,
  blocked_at timestamptz,
  reason text,
  updated_by uuid references auth.users(id) on delete set null,
  updated_at timestamptz not null default now()
);
create table if not exists public.community_message_reactions (
  message_id bigint not null references public.community_messages(id) on delete cascade,
  user_id uuid not null references auth.users(id) on delete cascade,
  emoji text not null check (emoji in ('👍','❤️','😂','👏','🔥','🎉','🤔','🙏','😮')),
  created_at timestamptz not null default now(),
  primary key (message_id,user_id,emoji)
);
create table if not exists public.community_badges (
  id bigint generated always as identity primary key,
  name text not null check (char_length(trim(name)) between 2 and 30),
  color text not null check (color ~ '^#[0-9A-Fa-f]{6}$'),
  created_by uuid not null references auth.users(id),
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now()
);
create table if not exists public.community_user_badges (
  user_id uuid not null references auth.users(id) on delete cascade,
  badge_id bigint not null references public.community_badges(id) on delete cascade,
  assigned_by uuid not null references auth.users(id),
  assigned_at timestamptz not null default now(),
  primary key (user_id,badge_id)
);
create table if not exists public.profile_photo_assets (
  user_id uuid primary key references auth.users(id) on delete cascade,
  object_key text not null,
  etag text,
  changed_at timestamptz,
  updated_at timestamptz not null default now()
);
create table if not exists public.profile_photo_metadata (
  user_id uuid primary key references auth.users(id) on delete cascade,
  object_key text not null,
  etag text,
  changed_at timestamptz,
  updated_at timestamptz not null default now()
);
alter table public.community_messages enable row level security;
alter table public.community_chat_reads enable row level security;
alter table public.community_chat_restrictions enable row level security;
alter table public.community_message_reactions enable row level security;
alter table public.community_badges enable row level security;
alter table public.community_user_badges enable row level security;
alter table public.profile_photo_assets enable row level security;
alter table public.profile_photo_metadata enable row level security;
insert into storage.buckets (id,name,public)
values ('specialty-badges','specialty-badges',true)
on conflict (id) do update set public = excluded.public;
