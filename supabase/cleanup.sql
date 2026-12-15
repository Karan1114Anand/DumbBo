-- DumbBo Moments hourly cleanup (Supabase). Run AFTER schema.sql, as a separate query.
-- First enable pg_cron: Dashboard > Database > Extensions > pg_cron > enable.
-- If this fails, Moments still work; expired rows are then only removed when senders unsend.
create extension if not exists pg_cron with schema pg_catalog;
select cron.schedule('dumbbo-cleanup', '0 * * * *', $$select public.dumbbo_cleanup()$$);
