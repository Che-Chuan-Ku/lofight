package com.crowdsiege.api.model;

public enum EventKind implements CodedEnum {
    SHOP_VIEW((short) 0),
    BUFF_PURCHASE((short) 1),
    AD_REWARD((short) 2),
    SEASON_REWARD((short) 3),
    /** Former ECPay top-up event (retired 2026-12-15); kept so old event rows still map. */
    TOPUP((short) 4);

    private final short code;

    EventKind(short code) {
        this.code = code;
    }

    @Override
    public short getCode() {
        return code;
    }
}
