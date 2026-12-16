-- Link every debtor collection to an income entry in the Cashbook.
-- This migration is additive and leaves historic ledger entries unchanged.
alter table public.store_debtor_ledger
 add column if not exists cashbook_entry_id uuid references public.store_cashbook_entries(id) on delete restrict;

create or replace function public.admin_add_debtor_ledger_entry(
 p_client_request_id uuid,p_customer_name text,p_customer_mobile text,p_entry_type text,p_amount numeric,p_description text
) returns jsonb language plpgsql security definer set search_path='' as $$
declare
 v_name text:=btrim(coalesce(p_customer_name,''));
 v_mobile text:=regexp_replace(coalesce(p_customer_mobile,''),'[^0-9]','','g');
 v_type text:=lower(btrim(coalesce(p_entry_type,'')));
 v_description text:=btrim(coalesce(p_description,''));
 v_existing public.store_debtor_ledger%rowtype;
 v_balance numeric(12,2):=0; v_after numeric(12,2); v_id uuid; v_cashbook_id uuid;
begin
 if auth.uid() is null or not public.is_store_admin() then raise exception 'Admin access required.'; end if;
 if p_client_request_id is null then raise exception 'Request ID required.'; end if;
 if char_length(v_name) not between 2 and 120 then raise exception 'Customer name 2-120 characters hona chahiye.'; end if;
 if char_length(v_mobile) not between 10 and 15 then raise exception 'Customer mobile 10-15 digits hona chahiye.'; end if;
 if v_type not in ('debit','payment') then raise exception 'Entry type debit ya payment hona chahiye.'; end if;
 if p_amount is null or p_amount<=0 or p_amount>10000000 then raise exception 'Amount positive aur valid hona chahiye.'; end if;
 if char_length(v_description) not between 2 and 240 then raise exception 'Description 2-240 characters hona chahiye.'; end if;
 perform pg_advisory_xact_lock(hashtextextended(v_mobile,0));
 select * into v_existing from public.store_debtor_ledger where client_request_id=p_client_request_id;
 if found then
  if v_existing.customer_mobile<>v_mobile or v_existing.entry_type<>v_type or v_existing.amount<>round(p_amount,2) then raise exception 'Request ID pehle kisi doosri ledger entry ke liye use ho chuki hai.'; end if;
  return jsonb_build_object('ok',true,'id',v_existing.id,'balance_after',v_existing.balance_after,'cashbook_entry_id',v_existing.cashbook_entry_id,'already_synced',true);
 end if;
 select coalesce(sum(case when entry_type='debit' then amount else -amount end),0) into v_balance from public.store_debtor_ledger where customer_mobile=v_mobile;
 v_balance:=round(v_balance,2);
 if v_type='payment' and p_amount>v_balance then raise exception 'Payment outstanding balance se zyada nahi ho sakti. Current bakaya ₹%.',v_balance; end if;
 v_after:=round(v_balance+case when v_type='debit' then p_amount else -p_amount end,2);
 if v_type='payment' then
  insert into public.store_cashbook_entries(business_date,entry_type,category,description,amount,created_by)
  values(current_date,'income','Debtor collection','Customer: '||v_name||' • '||v_mobile||' • '||v_description,round(p_amount,2),auth.uid())
  returning id into v_cashbook_id;
 end if;
 insert into public.store_debtor_ledger(client_request_id,customer_name,customer_mobile,entry_type,amount,description,balance_after,created_by,cashbook_entry_id)
 values(p_client_request_id,v_name,v_mobile,v_type,round(p_amount,2),v_description,v_after,auth.uid(),v_cashbook_id)
 returning id into v_id;
 return jsonb_build_object('ok',true,'id',v_id,'balance_after',v_after,'cashbook_entry_id',v_cashbook_id,'already_synced',false);
end; $$;
revoke all on function public.admin_add_debtor_ledger_entry(uuid,text,text,text,numeric,text) from public,anon;
grant execute on function public.admin_add_debtor_ledger_entry(uuid,text,text,text,numeric,text) to authenticated;
