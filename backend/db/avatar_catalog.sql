-- =====================================================================
-- wORGit avatar list. Run after the schema (fresh install) or after migrations/2026-11-29_avatars.sql.
-- Safe to run again: existing rows are updated, nothing is deleted.
--
-- avatar_id is also the image file name in the app: worgit-frontend/assets/avatars/<avatar_id>.png
-- Use lowercase letters, digits and dashes only (e.g. female-01). Keep this list and the app's
-- src/avatars/registry.ts in step: an id the app has no image for shows the neutral default.
--
-- To stop offering an avatar, set active = false (people already wearing it keep it).
-- Deleting a row instead moves everyone wearing it back to the neutral default.
-- The neutral default itself is not a row: it is what users.avatar_id = NULL shows (the same picture for
-- everyone, so nobody's gender shows before they choose). "Default Female" and "Default Male" are ordinary
-- avatars anyone can pick.
-- =====================================================================
BEGIN;
SET LOCAL search_path TO worgit;

INSERT INTO avatar_options (avatar_id, avatar_group, label, sort_order) VALUES
  ('female-00', 'FEMALE', 'Default Female', 0),
  ('female-01', 'FEMALE', 'Female 1',       1),
  ('female-02', 'FEMALE', 'Female 2',       2),
  ('male-00',   'MALE',   'Default Male',   0),
  ('male-01',   'MALE',   'Male 1',         1),
  ('male-02',   'MALE',   'Male 2',         2)
ON CONFLICT (avatar_id) DO UPDATE
  SET avatar_group = EXCLUDED.avatar_group,
      label        = EXCLUDED.label,
      sort_order   = EXCLUDED.sort_order,
      active       = true;

COMMIT;
