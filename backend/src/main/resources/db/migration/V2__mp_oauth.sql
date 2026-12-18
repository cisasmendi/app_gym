-- F6: OAuth de Mercado Pago con expiracion de token para refresco automatico.
ALTER TABLE mp_connections ADD COLUMN token_expires_at TEXT;
