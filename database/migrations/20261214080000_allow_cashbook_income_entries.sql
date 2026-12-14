alter table public.store_cashbook_entries
  drop constraint if exists store_cashbook_entries_entry_type_check;
alter table public.store_cashbook_entries
  add constraint store_cashbook_entries_entry_type_check
  check (entry_type in ('expense', 'income'));
