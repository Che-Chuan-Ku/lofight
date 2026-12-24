package com.crowdsiege.api.model;

public enum DeathCause implements CodedEnum {
    RED_BREACH((short) 0),
    BOSS_REACHED((short) 1),
    /** ver.C: every slot taken and nobody on the belt can board. */
    SLOTS_JAMMED((short) 2);

    private final short code;

    DeathCause(short code) {
        this.code = code;
    }

    @Override
    public short getCode() {
        return code;
    }
}
