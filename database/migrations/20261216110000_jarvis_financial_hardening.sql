-- JARVIS offer creation/activation and India-local Cashbook date hardening.
-- This is additive; no offer or ledger rows are created by this migration.
alter table public.store_offers add column if not exists client_request_id uuid;
create unique index if not exists store_offers_client_request_id_uidx
 on public.store_offers(client_request_id) where client_request_id is not null;

create or replace function public.admin_create_replace_active_offer(
 p_client_request_id uuid,p_title text,p_description text,p_code text,p_starts_at timestamptz,p_ends_at timestamptz,
 p_minimum_order numeric,p_offer_kind text,p_reward_product_id uuid,p_reward_price numeric,p_is_first_order_only boolean
) returns jsonb language plpgsql security definer set search_path='' as $$
declare
 v_title text:=btrim(coalesce(p_title,''));v_description text:=btrim(coalesce(p_description,''));
 v_code text:=upper(btrim(coalesce(p_code,'')));v_kind text:=lower(btrim(coalesce(p_offer_kind,'')));
 v_product public.store_products%rowtype;v_existing public.store_offers%rowtype;v_new_id uuid;v_deactivated integer;
begin
 if auth.uid() is null or not public.is_store_admin() then raise exception 'Admin access required.'; end if;
 if p_client_request_id is null then raise exception 'Request ID required.'; end if;
 if char_length(v_title) not between 3 and 120 then raise exception 'Offer title 3-120 characters hona chahiye.'; end if;
 if char_length(v_description)>1000 then raise exception 'Offer description 1000 characters se chhoti honi chahiye.'; end if;
 if v_code<>'' and v_code !~ '^[A-Z0-9-]{3,20}$' then raise exception 'Offer code 3-20 characters A-Z, 0-9 ya hyphen hona chahiye.'; end if;
 if p_starts_at is not null and p_ends_at is not null and p_ends_at<=p_starts_at then raise exception 'Offer end time start time ke baad hona chahiye.'; end if;
 if p_minimum_order is null or p_minimum_order<0 then raise exception 'Minimum order zero ya positive hona chahiye.'; end if;
 if v_kind not in ('discounted_product','free_product') then raise exception 'Offer kind discounted_product ya free_product hona chahiye.'; end if;
 if p_reward_price is null or p_reward_price<0 or (v_kind='free_product' and p_reward_price<>0) then raise exception 'Reward price valid nahi hai; free product ka price zero hona chahiye.'; end if;
 if p_reward_product_id is null then raise exception 'Reward product select karna zaroori hai.'; end if;
 select * into v_product from public.store_products where id=p_reward_product_id;
 if not found or not v_product.is_available then raise exception 'Reward product customer store par available hona chahiye.'; end if;
 perform pg_advisory_xact_lock(hashtextextended(p_client_request_id::text,0));
 select * into v_existing from public.store_offers where client_request_id=p_client_request_id;
 if found then
  if v_existing.title<>v_title or coalesce(v_existing.description,'')<>v_description or coalesce(v_existing.code,'')<>v_code or v_existing.reward_product_id<>p_reward_product_id or v_existing.offer_kind<>v_kind or v_existing.minimum_order<>round(p_minimum_order,2) or v_existing.reward_price<>round(p_reward_price,2) or v_existing.starts_at is distinct from p_starts_at or v_existing.ends_at is distinct from p_ends_at or v_existing.is_first_order_only<>coalesce(p_is_first_order,false) then raise exception 'Request ID pehle different offer ke liye use ho chuki hai.'; end if;
  return jsonb_build_object('ok',true,'offer_id',v_existing.id,'title',v_existing.title,'is_active',v_existing.is_active,'already_synced',true);
 end if;
 perform pg_advisory_xact_lock(hashtextextended('store_offers_single_active',0));
 if v_code<>'' and exists(select 1 from public.store_offers where code=v_code) then raise exception 'Offer code already exists. Unique code enter karein.'; end if;
 update public.store_offers set is_active=false where is_active=true;
 get diagnostics v_deactivated=row_count;
 insert into public.store_offers(client_request_id,title,description,code,discount_type,discount_value,minimum_order,starts_at,ends_at,is_first_order_only,is_active,offer_kind,reward_product_id,reward_price)
 values(p_client_request_id,v_title,nullif(v_description,''),nullif(v_code,''),'flat',0,round(p_minimum_order,2),p_starts_at,p_ends_at,coalesce(p_is_first_order,false),true,v_kind,p_reward_product_id,round(p_reward_price,2))
 returning id into v_new_id;
 return jsonb_build_object('ok',true,'offer_id',v_new_id,'title',v_title,'is_active',true,'deactivated_count',v_deactivated,'already_synced',false);
end; $$;
revoke all on function public.admin_create_replace_active_offer(uuid,text,text,text,timestamptz,timestamptz,numeric,text,uuid,numeric,boolean) from public,anon;
grant execute on function public.admin_create_replace_active_offer(uuid,text,text,text,timestamptz,timestamptz,numeric,text,uuid,numeric,boolean) to authenticated;

create or replace function public.admin_set_active_offer(p_offer_id uuid,p_is_active boolean)
returns jsonb language plpgsql security definer set search_path='' as $$
declare v_offer public.store_offers%rowtype;v_deactivated integer:=0;
begin
 if auth.uid() is null or not public.is_store_admin() then raise exception 'Admin access required.'; end if;
 if p_offer_id is null or p_is_active is null then raise exception 'Offer ID and active state required.'; end if;
 perform pg_advisory_xact_lock(hashtextextended('store_offers_single_active',0));
 select * into v_offer from public.store_offers where id=p_offer_id for update;
 if not found then raise exception 'Offer not found.'; end if;
 if p_is_active then
  update public.store_offers set is_active=false where is_active=true and id<>p_offer_id;
  get diagnostics v_deactivated=row_count;
 end if;
 update public.store_offers set is_active=p_is_active where id=p_offer_id;
 return jsonb_build_object('ok',true,'offer_id',p_offer_id,'is_active',p_is_active,'deactivated_count',v_deactivated);
end; $$;
revoke all on function public.admin_set_active_offer(uuid,boolean) from public,anon;
grant execute on function public.admin_set_active_offer(uuid,boolean) to authenticated;

create or replace function public.admin_add_debtor_ledger_entry(
 p_client_request_id uuid,p_customer_name text,p_customer_mobile text,p_entry_type text,p_amount numeric,p_description text
) returns jsonb language plpgsql security definer set search_path='' as $$
declare
 v_name text:=btrim(coalesce(p_customer_name,''));
 v_mobile text:=regexp_replace(coalesce(p_customer_mobile,''),'[^0-9]','','g');
 v_type text:=lower(btrim(coalesce(p_entry_type,'')));
 v_description text:=btrim(coalesce(p_description,''));
 v_existing public.store_debtor_ledger%rowtype;
 v_balance numeric(12,2):=0;v_after numeric(12,2);v_id uuid;v_cashbook_id uuid;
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
  values((now() at time zone 'Asia/Kolkata')::date,'income','Debtor collection','Customer: '||v_name||' • '||v_mobile||' • '||v_description,round(p_amount,2),auth.uid())
  returning id into v_cashbook_id;
 end if;
 insert into public.store_debtor_ledger(client_request_id,customer_name,customer_mobile,entry_type,amount,description,balance_after,created_by,cashbook_entry_id)
 values(p_client_request_id,v_name,v_mobile,v_type,round(p_amount,2),v_description,v_after,auth.uid(),v_cashbook_id)
 returning id into v_id;
 return jsonb_build_object('ok',true,'id',v_id,'balance_after',v_after,'cashbook_entry_id',v_cashbook_id,'already_synced',false);
end; $$;
revoke all on function public.admin_add_debtor_ledger_entry(uuid,text,text,text,numeric,text) from public,anon;
grant execute on function public.admin_add_debtor_ledger_entry(uuid,text,text,text,numeric,text) to authenticated;

create or replace function public.admin_settle_supplier_purchase(
 p_client_request_id uuid,p_purchase_id uuid,p_amount numeric,p_payment_method text,p_notes text default null
) returns jsonb language plpgsql security definer set search_path='' as $$
declare
 v_purchase public.store_inventory_purchases%rowtype;v_existing public.store_supplier_payment_transactions%rowtype;
 v_payment_id uuid;v_cashbook_id uuid;v_new_paid numeric(12,2);v_new_pending numeric(12,2);
begin
 if auth.uid() is null or not public.is_store_admin() then raise exception 'Admin access required.'; end if;
 if p_client_request_id is null or p_purchase_id is null then raise exception 'Request and purchase IDs are required.'; end if;
 if p_amount is null or p_amount<=0 then raise exception 'Payment amount must be positive.'; end if;
 if lower(coalesce(p_payment_method,'')) not in ('cash','upi','bank') then raise exception 'Payment method must be cash, UPI or bank.'; end if;
 perform pg_advisory_xact_lock(hashtextextended(p_client_request_id::text,0));
 select * into v_existing from public.store_supplier_payment_transactions where client_request_id=p_client_request_id;
 if found then
  select * into v_purchase from public.store_inventory_purchases where id=v_existing.purchase_id;
  return jsonb_build_object('ok',true,'payment_id',v_existing.id,'purchase_id',v_existing.purchase_id,'paid_amount',v_purchase.paid_amount,'pending_amount',v_purchase.pending_amount,'already_synced',true);
 end if;
 select * into v_purchase from public.store_inventory_purchases where id=p_purchase_id for update;
 if not found then raise exception 'Supplier purchase record not found.'; end if;
 if p_amount>v_purchase.pending_amount then raise exception 'Payment outstanding supplier balance se zyada nahi ho sakti. Current pending ₹%.',v_purchase.pending_amount; end if;
 v_new_paid:=round(v_purchase.paid_amount+p_amount,2);v_new_pending:=round(v_purchase.total_amount-v_new_paid,2);
 insert into public.store_cashbook_entries(business_date,entry_type,category,description,amount,created_by)
 values((now() at time zone 'Asia/Kolkata')::date,'expense','Supplier payment','Supplier: '||v_purchase.supplier_name||' • Purchase '||v_purchase.id::text||case when nullif(btrim(coalesce(p_notes,'')),'') is not null then ' • '||btrim(p_notes) else '' end,round(p_amount,2),auth.uid())
 returning id into v_cashbook_id;
 insert into public.store_supplier_payment_transactions(client_request_id,purchase_id,amount,payment_method,notes,cashbook_entry_id,created_by)
 values(p_client_request_id,p_purchase_id,round(p_amount,2),lower(p_payment_method),nullif(btrim(coalesce(p_notes,'')),''),v_cashbook_id,auth.uid())
 returning id into v_payment_id;
 update public.store_inventory_purchases set paid_amount=v_new_paid,pending_amount=v_new_pending where id=p_purchase_id;
 return jsonb_build_object('ok',true,'payment_id',v_payment_id,'purchase_id',p_purchase_id,'paid_amount',v_new_paid,'pending_amount',v_new_pending,'cashbook_entry_id',v_cashbook_id,'already_synced',false);
end; $$;
revoke all on function public.admin_settle_supplier_purchase(uuid,uuid,numeric,text,text) from public,anon;
grant execute on function public.admin_settle_supplier_purchase(uuid,uuid,numeric,text,text) to authenticated;
