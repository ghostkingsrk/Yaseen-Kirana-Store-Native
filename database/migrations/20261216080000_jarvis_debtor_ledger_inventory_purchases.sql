-- JARVIS debtor ledger and inventory purchase records.
-- Database migration was applied to project ijlakzfwilussjrrkpfr on 2026-12-16.

create table if not exists public.store_debtor_ledger (
 id uuid primary key default gen_random_uuid(),
 client_request_id uuid not null unique,
 customer_name text not null,
 customer_mobile text not null,
 entry_type text not null check(entry_type in ('debit','payment')),
 amount numeric(12,2) not null check(amount>0),
 description text not null,
 balance_after numeric(12,2) not null check(balance_after>=0),
 created_by uuid not null default auth.uid(),
 created_at timestamptz not null default now()
);
create index if not exists store_debtor_ledger_mobile_created_idx on public.store_debtor_ledger(customer_mobile,created_at desc);
alter table public.store_debtor_ledger enable row level security;
drop policy if exists "Admins read debtor ledger" on public.store_debtor_ledger;
create policy "Admins read debtor ledger" on public.store_debtor_ledger for select to authenticated using(public.is_store_admin());
revoke all on public.store_debtor_ledger from anon,authenticated;
grant select on public.store_debtor_ledger to authenticated;

create table if not exists public.store_inventory_purchases (
 id uuid primary key default gen_random_uuid(),
 client_request_id uuid not null unique,
 supplier_name text not null,
 invoice_number text,
 purchase_date date not null,
 total_amount numeric(12,2) not null check(total_amount>0),
 paid_amount numeric(12,2) not null default 0 check(paid_amount>=0 and paid_amount<=total_amount),
 pending_amount numeric(12,2) not null check(pending_amount>=0),
 payment_method text not null check(payment_method in ('cash','upi','bank','credit')),
 notes text,
 cashbook_entry_id uuid references public.store_cashbook_entries(id),
 created_by uuid not null default auth.uid(),
 created_at timestamptz not null default now()
);
create index if not exists store_inventory_purchases_date_idx on public.store_inventory_purchases(purchase_date desc,created_at desc);
create table if not exists public.store_inventory_purchase_items (
 id uuid primary key default gen_random_uuid(),
 purchase_id uuid not null references public.store_inventory_purchases(id) on delete restrict,
 product_id uuid not null references public.store_products(id) on delete restrict,
 product_name text not null,
 unit text not null,
 quantity numeric(12,3) not null check(quantity>0),
 unit_cost numeric(12,2) not null check(unit_cost>=0),
 line_total numeric(12,2) not null check(line_total>=0),
 created_at timestamptz not null default now()
);
create index if not exists store_inventory_purchase_items_purchase_idx on public.store_inventory_purchase_items(purchase_id);
alter table public.store_inventory_purchases enable row level security;
alter table public.store_inventory_purchase_items enable row level security;
drop policy if exists "Admins read inventory purchases" on public.store_inventory_purchases;
create policy "Admins read inventory purchases" on public.store_inventory_purchases for select to authenticated using(public.is_store_admin());
drop policy if exists "Admins read inventory purchase items" on public.store_inventory_purchase_items;
create policy "Admins read inventory purchase items" on public.store_inventory_purchase_items for select to authenticated using(public.is_store_admin());
revoke all on public.store_inventory_purchases,public.store_inventory_purchase_items from anon,authenticated;
grant select on public.store_inventory_purchases,public.store_inventory_purchase_items to authenticated;

create or replace function public.admin_add_debtor_ledger_entry(
 p_client_request_id uuid,p_customer_name text,p_customer_mobile text,p_entry_type text,p_amount numeric,p_description text
) returns jsonb language plpgsql security definer set search_path='' as $$
declare
 v_name text:=btrim(coalesce(p_customer_name,''));
 v_mobile text:=regexp_replace(coalesce(p_customer_mobile,''),'[^0-9]','','g');
 v_type text:=lower(btrim(coalesce(p_entry_type,'')));
 v_description text:=btrim(coalesce(p_description,''));
 v_existing public.store_debtor_ledger%rowtype;
 v_balance numeric(12,2):=0;
 v_after numeric(12,2);
 v_id uuid;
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
  return jsonb_build_object('ok',true,'id',v_existing.id,'balance_after',v_existing.balance_after,'already_synced',true);
 end if;
 select coalesce(sum(case when entry_type='debit' then amount else -amount end),0) into v_balance from public.store_debtor_ledger where customer_mobile=v_mobile;
 v_balance:=round(v_balance,2);
 if v_type='payment' and p_amount>v_balance then raise exception 'Payment outstanding balance se zyada nahi ho sakti. Current bakaya ₹%.',v_balance; end if;
 v_after:=round(v_balance+case when v_type='debit' then p_amount else -p_amount end,2);
 insert into public.store_debtor_ledger(client_request_id,customer_name,customer_mobile,entry_type,amount,description,balance_after,created_by)
 values(p_client_request_id,v_name,v_mobile,v_type,round(p_amount,2),v_description,v_after,auth.uid()) returning id into v_id;
 return jsonb_build_object('ok',true,'id',v_id,'balance_after',v_after,'already_synced',false);
end; $$;
revoke all on function public.admin_add_debtor_ledger_entry(uuid,text,text,text,numeric,text) from public,anon;
grant execute on function public.admin_add_debtor_ledger_entry(uuid,text,text,text,numeric,text) to authenticated;

create or replace function public.admin_record_inventory_purchase(
 p_client_request_id uuid,p_supplier_name text,p_invoice_number text,p_purchase_date date,p_payment_method text,p_paid_amount numeric,p_notes text,p_items jsonb
) returns jsonb language plpgsql security definer set search_path='' as $$
declare
 v_supplier text:=btrim(coalesce(p_supplier_name,''));
 v_method text:=lower(btrim(coalesce(p_payment_method,'')));
 v_total numeric(12,2):=0;
 v_paid numeric(12,2):=round(coalesce(p_paid_amount,0),2);
 v_purchase_id uuid;
 v_cashbook_id uuid;
 v_item jsonb;
 v_product_id uuid;
 v_product public.store_products%rowtype;
 v_qty numeric(12,3);
 v_cost numeric(12,2);
 v_line numeric(12,2);
 v_existing public.store_inventory_purchases%rowtype;
begin
 if auth.uid() is null or not public.is_store_admin() then raise exception 'Admin access required.'; end if;
 if p_client_request_id is null then raise exception 'Request ID required.'; end if;
 if char_length(v_supplier) not between 2 and 120 then raise exception 'Supplier name 2-120 characters hona chahiye.'; end if;
 if p_purchase_date is null then raise exception 'Purchase date required.'; end if;
 if v_method not in ('cash','upi','bank','credit') then raise exception 'Payment method cash, UPI, bank ya credit hona chahiye.'; end if;
 if p_items is null or jsonb_typeof(p_items)<>'array' or jsonb_array_length(p_items) not between 1 and 50 then raise exception 'Purchase mein 1-50 valid items hone chahiye.'; end if;
 if v_paid<0 then raise exception 'Paid amount negative nahi ho sakta.'; end if;
 select * into v_existing from public.store_inventory_purchases where client_request_id=p_client_request_id;
 if found then return jsonb_build_object('ok',true,'id',v_existing.id,'total_amount',v_existing.total_amount,'paid_amount',v_existing.paid_amount,'pending_amount',v_existing.pending_amount,'already_synced',true); end if;
 for v_item in select value from jsonb_array_elements(p_items) loop
  v_product_id:=(v_item->>'product_id')::uuid;v_qty:=(v_item->>'quantity')::numeric;v_cost:=(v_item->>'unit_cost')::numeric;
  if v_qty is null or v_qty<=0 or v_cost is null or v_cost<0 then raise exception 'Har item ki quantity positive aur unit cost zero ya positive honi chahiye.'; end if;
  select * into v_product from public.store_products where id=v_product_id for update;
  if not found then raise exception 'Purchase product catalogue mein nahi mila.'; end if;
  v_line:=round(v_qty*v_cost,2);v_total:=v_total+v_line;
 end loop;
 v_total:=round(v_total,2);
 if v_total<=0 then raise exception 'Purchase total zero se zyada hona chahiye.'; end if;
 if v_paid>v_total then raise exception 'Paid amount purchase total se zyada nahi ho sakta.'; end if;
 if v_method='credit' and v_paid<>0 then raise exception 'Credit purchase ke liye paid amount zero rakhein.'; end if;
 insert into public.store_inventory_purchases(client_request_id,supplier_name,invoice_number,purchase_date,total_amount,paid_amount,pending_amount,payment_method,notes,created_by)
 values(p_client_request_id,v_supplier,nullif(btrim(coalesce(p_invoice_number,'')),''),p_purchase_date,v_total,v_paid,round(v_total-v_paid,2),v_method,nullif(btrim(coalesce(p_notes,'')),''),auth.uid()) returning id into v_purchase_id;
 for v_item in select value from jsonb_array_elements(p_items) loop
  v_product_id:=(v_item->>'product_id')::uuid;v_qty:=(v_item->>'quantity')::numeric;v_cost:=(v_item->>'unit_cost')::numeric;
  select * into v_product from public.store_products where id=v_product_id for update;
  v_line:=round(v_qty*v_cost,2);
  insert into public.store_inventory_purchase_items(purchase_id,product_id,product_name,unit,quantity,unit_cost,line_total)
  values(v_purchase_id,v_product_id,v_product.name_en,v_product.unit,v_qty,v_cost,v_line);
  update public.store_products set stock_qty=stock_qty+v_qty,purchase_cost=v_cost,updated_at=now() where id=v_product_id;
 end loop;
 if v_paid>0 then
  insert into public.store_cashbook_entries(business_date,entry_type,category,description,amount,created_by)
  values(p_purchase_date,'expense','Inventory purchase','Supplier: '||v_supplier||case when coalesce(btrim(p_invoice_number),'')<>'' then ' • Invoice: '||btrim(p_invoice_number) else '' end,v_paid,auth.uid())
  returning id into v_cashbook_id;
  update public.store_inventory_purchases set cashbook_entry_id=v_cashbook_id where id=v_purchase_id;
 end if;
 return jsonb_build_object('ok',true,'id',v_purchase_id,'total_amount',v_total,'paid_amount',v_paid,'pending_amount',round(v_total-v_paid,2),'cashbook_entry_id',v_cashbook_id,'already_synced',false);
end; $$;
revoke all on function public.admin_record_inventory_purchase(uuid,text,text,date,text,numeric,text,jsonb) from public,anon;
grant execute on function public.admin_record_inventory_purchase(uuid,text,text,date,text,numeric,text,jsonb) to authenticated;

create or replace function public.admin_get_debtor_balances(p_customer_mobile text default null)
returns jsonb language plpgsql security definer set search_path='' as $$
declare v_mobile text:=regexp_replace(coalesce(p_customer_mobile,''),'[^0-9]','','g');v_result jsonb;
begin
 if auth.uid() is null or not public.is_store_admin() then raise exception 'Admin access required.'; end if;
 if v_mobile<>'' then
  select coalesce(jsonb_agg(to_jsonb(x) order by x.created_at desc),'[]'::jsonb) into v_result
  from (select * from public.store_debtor_ledger where customer_mobile=v_mobile order by created_at desc limit 100) x;
 else
  select coalesce(jsonb_agg(to_jsonb(x) order by x.customer_name),'[]'::jsonb) into v_result
  from (select customer_mobile,max(customer_name) customer_name,round(sum(case when entry_type='debit' then amount else -amount end),2) balance,max(created_at) created_at from public.store_debtor_ledger group by customer_mobile having round(sum(case when entry_type='debit' then amount else -amount end),2)>0) x;
 end if;
 return coalesce(v_result,'[]'::jsonb);
end; $$;
revoke all on function public.admin_get_debtor_balances(text) from public,anon;
grant execute on function public.admin_get_debtor_balances(text) to authenticated;
