-- Platform accounts (database "account"). One row per person; shared by every game on the platform.
CREATE TABLE accounts (
    id                  uuid         PRIMARY KEY,
    -- Always stored lower-case (AccountService normalises before every read and write).
    email               varchar(254) NOT NULL,
    -- bcrypt; NULL for Google-only accounts (including password accounts taken over by Google sign-in).
    password_hash       varchar(100) NULL,
    google_sub          varchar(255) NULL,
    email_verified      boolean      NOT NULL DEFAULT false,
    nickname            varchar(64)  NOT NULL,
    status              varchar(16)  NOT NULL DEFAULT 'active',
    created_at          timestamptz  NOT NULL DEFAULT now(),
    last_login_at       timestamptz  NULL,
    password_changed_at timestamptz  NULL,
    CONSTRAINT ck_accounts_email_lower CHECK (email = lower(email)),
    CONSTRAINT ck_accounts_status CHECK (status IN ('active', 'disabled'))
);
CREATE UNIQUE INDEX uk_accounts_email ON accounts (email);
CREATE UNIQUE INDEX uk_accounts_google_sub ON accounts (google_sub) WHERE google_sub IS NOT NULL;

-- Refresh tokens: only the SHA-256 of the random token is stored. Every use rotates the token inside its family
-- (one family per sign-in). Presenting a token that was already rotated is treated as theft: every token of the
-- account is revoked.
CREATE TABLE refresh_tokens (
    id          uuid        PRIMARY KEY,
    account_id  uuid        NOT NULL REFERENCES accounts (id) ON DELETE CASCADE,
    family_id   uuid        NOT NULL,
    token_hash  char(64)    NOT NULL,
    created_at  timestamptz NOT NULL DEFAULT now(),
    expires_at  timestamptz NOT NULL,
    used_at     timestamptz NULL,
    replaced_by uuid        NULL,
    revoked_at  timestamptz NULL
);
CREATE UNIQUE INDEX uk_refresh_tokens_hash ON refresh_tokens (token_hash);
CREATE INDEX idx_refresh_tokens_account ON refresh_tokens (account_id);
CREATE INDEX idx_refresh_tokens_family ON refresh_tokens (family_id);
CREATE INDEX idx_refresh_tokens_expires ON refresh_tokens (expires_at);
