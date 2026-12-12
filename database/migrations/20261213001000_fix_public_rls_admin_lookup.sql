-- Prevent anon requests from directly reading store_admin_users through public SELECT policies.
-- The SECURITY DEFINER helper returns only a boolean and checks auth.uid() internally.
grant execute on function public.is_store_admin() to anon, authenticated;

drop policy if exists "Public can view active banners" on public.store_banners;
create policy "Public can view active banners" on public.store_banners
for select to anon, authenticated
using (
  ((is_active = true) and (starts_at is null or starts_at <= now()) and (ends_at is null or ends_at >= now()))
  or public.is_store_admin()
);

drop policy if exists "Public can view active categories" on public.store_categories;
create policy "Public can view active categories" on public.store_categories
for select to anon, authenticated
using (is_active = true or public.is_store_admin());

drop policy if exists "Public can read delivery settings" on public.store_delivery_settings;
create policy "Public can read delivery settings" on public.store_delivery_settings
for select to anon, authenticated
using (true);

drop policy if exists "Public can view active festival products" on public.store_festival_campaign_products;
create policy "Public can view active festival products" on public.store_festival_campaign_products
for select to anon, authenticated
using (
  exists (
    select 1 from public.store_festival_campaigns c
    where c.id = store_festival_campaign_products.campaign_id
      and c.is_active
      and (now() at time zone 'Asia/Kolkata')::date between c.start_date and c.end_date
  )
  or public.is_store_admin()
);

drop policy if exists "Public can view active festival campaigns" on public.store_festival_campaigns;
create policy "Public can view active festival campaigns" on public.store_festival_campaigns
for select to anon, authenticated
using (
  (is_active and (now() at time zone 'Asia/Kolkata')::date between start_date and end_date)
  or public.is_store_admin()
);

drop policy if exists "Public can view active offers" on public.store_offers;
create policy "Public can view active offers" on public.store_offers
for select to anon, authenticated
using (
  (is_active = true and (starts_at is null or starts_at <= now()) and (ends_at is null or ends_at >= now()))
  or public.is_store_admin()
);

drop policy if exists "Public can read payment settings" on public.store_payment_settings;
create policy "Public can read payment settings" on public.store_payment_settings
for select to anon, authenticated
using (true);

drop policy if exists "Public can read price options for available products" on public.store_product_price_options;
create policy "Public can read price options for available products" on public.store_product_price_options
for select to anon, authenticated
using (
  (is_active = true and exists (
    select 1 from public.store_products p
    where p.id = store_product_price_options.product_id and p.is_available = true
  ))
  or public.is_store_admin()
);

drop policy if exists "Public can read pricing for available products" on public.store_product_pricing;
create policy "Public can read pricing for available products" on public.store_product_pricing
for select to anon, authenticated
using (
  exists (
    select 1 from public.store_products p
    where p.id = store_product_pricing.product_id and p.is_available = true
  )
  or public.is_store_admin()
);

drop policy if exists "Public can read approved product reviews" on public.store_product_reviews;
create policy "Public can read approved product reviews" on public.store_product_reviews
for select to anon, authenticated
using (status = 'approved' or public.is_store_admin());

drop policy if exists "Public can view available products" on public.store_products;
create policy "Public can view available products" on public.store_products
for select to anon, authenticated
using (is_available = true or public.is_store_admin());

drop policy if exists "Public can read shop status" on public.store_shop_control;
create policy "Public can read shop status" on public.store_shop_control
for select to anon, authenticated
using (true);
