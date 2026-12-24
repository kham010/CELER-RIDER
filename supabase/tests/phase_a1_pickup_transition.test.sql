-- SPEC-01 Phase A1 regression tests.
-- Run with: supabase test db
begin;

select plan(4);

select has_function(
  'public',
  'advance_delivery_stage',
  array['uuid', 'public.delivery_stage'],
  'advance_delivery_stage(uuid, delivery_stage) exists'
);

select function_is_definer(
  'public',
  'advance_delivery_stage',
  array['uuid', 'public.delivery_stage'],
  'stage transition RPC remains SECURITY DEFINER'
);

select ok(
  position(
    'p_to = ''EN_ROUTE_TO_DROPOFF'''
    in pg_get_functiondef('public.advance_delivery_stage(uuid, public.delivery_stage)'::regprocedure)
  ) = 0,
  'ordinary stage RPC cannot request EN_ROUTE_TO_DROPOFF'
);

select ok(
  position(
    'p_to = ''ARRIVED_AT_DROPOFF'''
    in pg_get_functiondef('public.advance_delivery_stage(uuid, public.delivery_stage)'::regprocedure)
  ) > 0,
  'ordinary stage RPC still supports arrival at dropoff'
);

select * from finish();
rollback;
