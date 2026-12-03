REVOKE ALL PRIVILEGES ON TABLE public.app_catalog_state FROM service_role;
GRANT SELECT ON TABLE public.app_catalog_state TO service_role;
