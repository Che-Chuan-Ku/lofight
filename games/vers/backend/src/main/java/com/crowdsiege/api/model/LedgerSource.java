package com.crowdsiege.api.model;

public enum LedgerSource implements CodedEnum {
    BOSS_REWARD((short) 0),
    MERGE_IN((short) 1),
    BUFF_PURCHASE((short) 2),
    AD_REWARD((short) 3),
    SEASON_REWARD((short) 4),
    /** Former ECPay top-up credit (retired 2026-12-15); kept so old ledger rows still map. */
    TOPUP((short) 5);

    private final short code;

    LedgerSource(short code) {
        this.code = code;
    }

    @Override
    public short getCode() {
        return code;
    }
}
