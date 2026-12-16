-- JARVIS counter-credit ledger linkage and supplier payment settlement.
-- Admin-only write RPCs; no direct client table writes.
alter table public.store_debtor_ledger add column if not exists counter_sale_id uuid references public.store_counter_sales(id) on delete restrict;
create unique index if not exists store_debtor_ledger_counter_sale_uidx on public.store_debtor_ledger(counter_sale_id) where counter_sale_id is not null;
insert into public.store_debtor_ledger(client_request_id,customer_name,customer_mobile,entry_type,amount,description,balance_after,created_by,counter_sale_id)
select s.id,coalesce(nullif(btrim(s.customer_name),''),'Counter customer'),regexp_replace(s.customer_mobile,'[^0-9]','','g'),'debit',s.subtotal,'Counter bill #'||s.counter_number||' (legacy pending bill)',0,s.created_by,s.id
from public.store_counter_sales s
where s.payment_status='pending' and s.subtotal>0 and char_length(regexp_replace(coalesce(s.customer_mobile,''),'[^0-9]','','g')) between 10 and 15
and not exists(select 1 from public.store_debtor_ledger d where d.counter_sale_id=s.id);
with ordered as (
 select id,round(sum(case when entry_type='debit' then amount else -amount end) over(partition by customer_mobile order by created_at,id rows between unbounded preceding and current row),2) running
 from public.store_debtor_ledger
)
update public.store_debtor_ledger d set balance_after=o.running from ordered o where o.id=d.id;

create table if not exists public.store_supplier_payment_transactions (
 id uuid primary key default gen_random_uuid(),client_request_id uuid not null unique,
 purchase_id uuid not null references public.store_inventory_purchases(id) on delete restrict,
 amount numeric(12,2) not null check(amount>0),payment_method text not null check(payment_method in ('cash','upi','bank')),
 notes text,cashbook_entry_id uuid references public.store_cashbook_entries(id),
 created_by uuid not null default auth.uid(),created_at timestamptz not null default now()
);
create index if not exists store_supplier_payments_purchase_idx on public.store_supplier_payment_transactions(purchase_id,created_at desc);
alter table public.store_supplier_payment_transactions enable row level security;
drop policy if exists "Admins read supplier payments" on public.store_supplier_payment_transactions;
create policy "Admins read supplier payments" on public.store_supplier_payment_transactions for select to authenticated using(public.is_store_admin());
revoke all on public.store_supplier_payment_transactions from anon,authenticated;
grant select on public.store_supplier_payment_transactions to authenticated;

create or replace function public.admin_settle_supplier_purchase(p_client_request_id uuid,p_purchase_id uuid,p_amount numeric,p_payment_method text,p_notes text default null)
returns jsonb language plpgsql security definer set search_path=''
as $$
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
 values(current_date,'expense','Supplier payment','Supplier: '||v_purchase.supplier_name||' • Purchase '||v_purchase.id::text||case when nullif(btrim(coalesce(p_notes,'')),'') is not null then ' • '||btrim(p_notes) else '' end,round(p_amount,2),auth.uid())
 returning id into v_cashbook_id;
 insert into public.store_supplier_payment_transactions(client_request_id,purchase_id,amount,payment_method,notes,cashbook_entry_id,created_by)
 values(p_client_request_id,p_purchase_id,round(p_amount,2),lower(p_payment_method),nullif(btrim(coalesce(p_notes,'')),''),v_cashbook_id,auth.uid())
 returning id into v_payment_id;
 update public.store_inventory_purchases set paid_amount=v_new_paid,pending_amount=v_new_pending where id=p_purchase_id;
 return jsonb_build_object('ok',true,'payment_id',v_payment_id,'purchase_id',p_purchase_id,'paid_amount',v_new_paid,'pending_amount',v_new_pending,'cashbook_entry_id',v_cashbook_id,'already_synced',false);
end;
$$;
revoke all on function public.admin_settle_supplier_purchase(uuid,uuid,numeric,text,text) from public,anon;
grant execute on function public.admin_settle_supplier_purchase(uuid,uuid,numeric,text,text) to authenticated;

create or replace function public.create_counter_sale_with_balance(p_client_bill_id uuid,p_customer_name text,p_customer_mobile text,p_payment_method text,p_payment_status text,p_notes text,p_items jsonb,p_previous_balance numeric)
returns jsonb language plpgsql security definer set search_path=''
as $function$
declare
 v_result jsonb;v_sale_id uuid;v_previous_balance numeric(12,2);v_subtotal numeric(12,2);v_total numeric(12,2);
 v_mobile text:=regexp_replace(coalesce(p_customer_mobile,''),'[^0-9]','','g');v_name text:=btrim(coalesce(p_customer_name,''));
 v_sale public.store_counter_sales%rowtype;v_running numeric(12,2):=0;
begin
 if auth.uid() is null or not public.is_store_admin() then raise exception 'Admin access required.'; end if;
 if p_previous_balance is null or p_previous_balance<0 then raise exception 'Pichla bakaya zero ya usse zyada hona chahiye'; end if;
 if jsonb_typeof(p_items)<>'array' then raise exception 'Bill items invalid hain'; end if;
 if lower(coalesce(p_payment_status,''))='pending' and (char_length(v_name)<2 or char_length(v_mobile) not between 10 and 15) then raise exception 'Udhaar counter bill ke liye customer ka naam aur 10-15 digit mobile zaroori hai.'; end if;
 if jsonb_array_length(p_items)=0 and p_previous_balance>0 then p_items:=jsonb_build_array(jsonb_build_object('product_name','Previous balance collection','unit','adjustment','quantity',1,'unit_price',0,'is_custom',true)); end if;
 v_result:=public.create_counter_sale_idempotent(p_client_bill_id,p_customer_name,p_customer_mobile,p_payment_method,p_payment_status,p_notes,p_items);
 v_sale_id:=(v_result->>'id')::uuid;
 if coalesce((v_result->>'already_synced')::boolean,false) then
  select s.previous_balance,s.subtotal,s.total into v_previous_balance,v_subtotal,v_total from public.store_counter_sales s where s.id=v_sale_id;
 else
  update public.store_counter_sales s set previous_balance=round(p_previous_balance,2),total=s.subtotal+round(p_previous_balance,2) where s.id=v_sale_id
  returning s.previous_balance,s.subtotal,s.total into v_previous_balance,v_subtotal,v_total;
 end if;
 select * into v_sale from public.store_counter_sales where id=v_sale_id;
 if v_sale.payment_status='pending' and v_sale.subtotal>0 and char_length(v_mobile) between 10 and 15 then
  perform pg_advisory_xact_lock(hashtextextended(v_mobile,0));
  if not exists(select 1 from public.store_debtor_ledger where counter_sale_id=v_sale_id) then
   select coalesce(sum(case when entry_type='debit' then amount else -amount end),0) into v_running from public.store_debtor_ledger where customer_mobile=v_mobile;
   insert into public.store_debtor_ledger(client_request_id,customer_name,customer_mobile,entry_type,amount,description,balance_after,created_by,counter_sale_id)
   values(v_sale.id,coalesce(nullif(v_name,''),'Counter customer'),v_mobile,'debit',v_sale.subtotal,'Counter bill #'||v_sale.counter_number,round(v_running+v_sale.subtotal,2),v_sale.created_by,v_sale.id);
  end if;
 end if;
 return v_result||jsonb_build_object('previous_balance',v_previous_balance,'subtotal',v_subtotal,'total',v_total);
end;
$function$;
revoke all on function public.create_counter_sale_with_balance(uuid,text,text,text,text,text,jsonb,numeric) from public,anon;
grant execute on function public.create_counter_sale_with_balance(uuid,text,text,text,text,text,jsonb,numeric) to authenticated;
