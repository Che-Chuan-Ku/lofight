-- Tokens handed out inside the grace window of an already rotated token point at that token, so the number of
-- siblings one old token can spawn is capped (see RefreshTokenService).
ALTER TABLE refresh_tokens ADD COLUMN grace_of uuid NULL;
CREATE INDEX idx_refresh_tokens_grace_of ON refresh_tokens (grace_of) WHERE grace_of IS NOT NULL;
