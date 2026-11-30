-- =====================================================================
-- wORGit migration 2026-11-29: avatars, gender and the avatar notice
--
-- Run ONCE on the database you already have (Supabase > SQL Editor), BEFORE starting the new backend,
-- then run db/avatar_catalog.sql. Running it again is harmless: every step checks first.
-- Nothing is deleted: rows, accounts and passwords stay as they are.
--
-- What it changes
--   1) new table avatar_options (the avatars people can pick)
--   2) users: gender, avatar_id (null = neutral default), avatar_notice_sent
--      (avatars now belong to users, so facilitators and advisers can have one too)
--   3) students.avatar_id is removed: the app never used it (the migration stops if it holds any value)
--   4) notifications.type accepts AVATAR (the one-time "choose your avatar" notice)
--   5) the new table gets the same Supabase protection as the others (RLS on, no API access)
-- Fresh installs do not need this file: worgit_schema_empty.sql already has all of it.
-- =====================================================================
BEGIN;
SET LOCAL search_path TO worgit;

DO $$
BEGIN
  IF NOT EXISTS (SELECT 1 FROM information_schema.tables
                  WHERE table_schema = 'worgit' AND table_name = 'users') THEN
    RAISE EXCEPTION 'Schema worgit has no users table. Run worgit_schema_empty.sql first.';
  END IF;
END $$;

-- 1) the avatar list ---------------------------------------------------------
CREATE TABLE IF NOT EXISTS avatar_options (
  avatar_id    text PRIMARY KEY CHECK (avatar_id ~ '^[a-z0-9][a-z0-9-]{0,39}$'),  -- also the image file name
  avatar_group text NOT NULL CHECK (avatar_group IN ('MALE', 'FEMALE', 'NEUTRAL')),
  label        text NOT NULL CHECK (char_length(label) BETWEEN 1 AND 40),
  sort_order   int  NOT NULL DEFAULT 0,
  active       boolean NOT NULL DEFAULT true      -- false = no longer offered; people wearing it keep it
);

-- 2) users ------------------------------------------------------------------------
ALTER TABLE users ADD COLUMN IF NOT EXISTS gender text;
ALTER TABLE users ADD COLUMN IF NOT EXISTS avatar_id text;
ALTER TABLE users ADD COLUMN IF NOT EXISTS avatar_notice_sent boolean NOT NULL DEFAULT false;

DO $$
BEGIN
  IF NOT EXISTS (SELECT 1 FROM pg_constraint
                  WHERE conrelid = 'worgit.users'::regclass AND conname = 'users_gender_check') THEN
    ALTER TABLE users ADD CONSTRAINT users_gender_check
      CHECK (gender IN ('MALE', 'FEMALE', 'PREFER_NOT_TO_SAY'));        -- null = not answered yet
  END IF;
  IF NOT EXISTS (SELECT 1 FROM pg_constraint
                  WHERE conrelid = 'worgit.users'::regclass AND conname = 'users_avatar_id_fkey') THEN
    ALTER TABLE users ADD CONSTRAINT users_avatar_id_fkey
      FOREIGN KEY (avatar_id) REFERENCES avatar_options (avatar_id) ON UPDATE CASCADE ON DELETE SET NULL;
  END IF;
END $$;

-- 3) students.avatar_id (never used by the app) --------------------------------
DO $$
BEGIN
  IF EXISTS (SELECT 1 FROM information_schema.columns
              WHERE table_schema = 'worgit' AND table_name = 'students' AND column_name = 'avatar_id') THEN
    IF EXISTS (SELECT 1 FROM worgit.students WHERE avatar_id IS NOT NULL) THEN
      RAISE EXCEPTION 'students.avatar_id holds values. Copy them somewhere first, set them to NULL, then run this again.';
    END IF;
    ALTER TABLE worgit.students DROP COLUMN avatar_id;
  END IF;
END $$;

-- 4) notifications.type gets AVATAR ----------------------------------------------
-- Drops whichever CHECK lists the old types (whatever its name), then adds the new list.
DO $$
DECLARE c record;
BEGIN
  FOR c IN SELECT conname FROM pg_constraint
            WHERE conrelid = 'worgit.notifications'::regclass AND contype = 'c'
              AND pg_get_constraintdef(oid) LIKE '%PEER_CONNECTION%' LOOP
    EXECUTE format('ALTER TABLE worgit.notifications DROP CONSTRAINT %I', c.conname);
  END LOOP;
END $$;
ALTER TABLE notifications ADD CONSTRAINT notifications_type_check
  CHECK (type IN ('PEER_CONNECTION', 'APPLICATION', 'ACHIEVEMENT', 'AVATAR'));

-- 5) Supabase protection for the new table ------------------------------------------
ALTER TABLE avatar_options ENABLE ROW LEVEL SECURITY;
DO $$
BEGIN
  IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'anon') THEN   -- only exists on Supabase
    EXECUTE 'REVOKE ALL ON worgit.avatar_options FROM anon, authenticated';
  END IF;
END $$;

COMMIT;

-- Check (optional):
--   SELECT column_name FROM information_schema.columns
--    WHERE table_schema = 'worgit' AND table_name = 'users' ORDER BY ordinal_position;
