-- Deleting a job now soft-deletes its payments and shopping items too. Rows that were left behind
-- by jobs deleted before that rule are cleaned up here, the same way the application does it
-- (deleted_at, updated_at and version change, so that synchronization notices).
UPDATE payment p
   SET deleted_at = now(), updated_at = now(), version = p.version + 1
 WHERE p.deleted_at IS NULL
   AND EXISTS (SELECT 1 FROM job j WHERE j.id = p.job_id AND j.deleted_at IS NOT NULL);

UPDATE shopping_item s
   SET deleted_at = now(), updated_at = now(), version = s.version + 1
 WHERE s.deleted_at IS NULL
   AND EXISTS (SELECT 1 FROM job j WHERE j.id = s.job_id AND j.deleted_at IS NOT NULL);
