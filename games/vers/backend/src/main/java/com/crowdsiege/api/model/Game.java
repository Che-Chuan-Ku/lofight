package com.crowdsiege.api.model;

/**
 * Game served by this backend. Runs, boards, wallets and the coin ledger are separate per game.
 */
public enum Game implements CodedEnum {
    VERS((short) 0),
    VERC((short) 1);

    private final short code;

    Game(short code) {
        this.code = code;
    }

    @Override
    public short getCode() {
        return code;
    }
}
