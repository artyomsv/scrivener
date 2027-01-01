CREATE POLICY trial_all_rows ON vault.data_key FOR DELETE TO docvault_app USING (true);
