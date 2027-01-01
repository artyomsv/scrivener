-- Part 02, sections 6.3 and 14.2. The deletion of an account takes all keys of its vault away. A
-- request or a step of a key change can have passed its checks before that and write after it. So the
-- database refuses each new row with a key while the vault is CLOSING. The lock makes the writer and
-- the deletion wait for each other.
CREATE FUNCTION vault.refuse_closing() RETURNS trigger
LANGUAGE plpgsql SECURITY INVOKER SET search_path = pg_catalog
AS $$
DECLARE
  vault_state text;
BEGIN
  SELECT v.state INTO vault_state FROM vault.vault v WHERE v.id = NEW.vault_id FOR SHARE;
  -- Without a vault of this user, the policy of the table gives the answer.
  IF vault_state = 'CLOSING' THEN
    RAISE EXCEPTION 'vault closing' USING ERRCODE = 'DV002';
  END IF;
  RETURN NEW;
END
$$;
-- A trigger needs no right to run its function.
REVOKE ALL ON FUNCTION vault.refuse_closing() FROM PUBLIC;

-- An UPDATE needs no trigger: after the deletion of the keys there is no row to change.
CREATE TRIGGER data_key_closing_tr BEFORE INSERT ON vault.data_key
  FOR EACH ROW EXECUTE FUNCTION vault.refuse_closing();
CREATE TRIGGER old_vault_key_closing_tr BEFORE INSERT ON vault.old_vault_key
  FOR EACH ROW EXECUTE FUNCTION vault.refuse_closing();
CREATE TRIGGER unlock_method_closing_tr BEFORE INSERT ON vault.unlock_method
  FOR EACH ROW EXECUTE FUNCTION vault.refuse_closing();
CREATE TRIGGER vault_session_closing_tr BEFORE INSERT ON session.vault_session
  FOR EACH ROW EXECUTE FUNCTION vault.refuse_closing();
