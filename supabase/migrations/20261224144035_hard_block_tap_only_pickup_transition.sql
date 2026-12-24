-- Phase A1: hard-block tap-only pickup completion.
-- Pickup completion must use the dedicated server-verified Pickup QR/OTP flow.
-- This does not modify Customer Delivery QR/OTP verification.

CREATE OR REPLACE FUNCTION public.advance_delivery_stage(
  p_delivery_id uuid,
  p_to public.delivery_stage
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path TO ''
AS $function$
DECLARE
  v_uid uuid := (SELECT auth.uid());
  d public.deliveries;
BEGIN
  IF v_uid IS NULL THEN
    RAISE EXCEPTION 'unauthenticated';
  END IF;

  SELECT *
    INTO d
    FROM public.deliveries
   WHERE id = p_delivery_id
     AND rider_id = v_uid
   FOR UPDATE;

  IF NOT FOUND THEN
    RAISE EXCEPTION 'delivery_not_found';
  END IF;

  IF d.stage = p_to THEN
    RETURN public.build_delivery_json(d.id);
  END IF;

  IF NOT (
    (d.stage = 'EN_ROUTE_TO_PICKUP' AND p_to = 'ARRIVED_AT_PICKUP')
    OR
    (d.stage = 'EN_ROUTE_TO_DROPOFF' AND p_to = 'ARRIVED_AT_DROPOFF')
  ) THEN
    RAISE EXCEPTION 'invalid_transition';
  END IF;

  IF p_to = 'ARRIVED_AT_PICKUP' THEN
    UPDATE public.deliveries
       SET stage = p_to,
           arrived_at_pickup_at = now()
     WHERE id = d.id;
  ELSE
    UPDATE public.deliveries
       SET stage = p_to,
           arrived_at_dropoff_at = now()
     WHERE id = d.id;
  END IF;

  RETURN public.build_delivery_json(d.id);
END;
$function$;
