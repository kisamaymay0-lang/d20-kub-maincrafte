package com.yourserver.adaptation;

/** Rolls at startup and once per minute of powered playback, never per audio frame. */
enum CassetteFault {
    NONE, STOP, EJECT, BREAK;

    static CassetteFault startup(int wear, int roll, int outcome) {
        int chance = switch (wear) {
            case 0 -> 4;
            case 1 -> 10;
            case 2 -> 20;
            case 3 -> 50;
            default -> 0;
        };
        if (roll >= chance) return NONE;
        return outcome < 50 ? STOP : outcome < 92 ? EJECT : BREAK;
    }

    static CassetteFault running(int wear, int roll) {
        if (wear != 3) return NONE;
        return roll < 1 ? BREAK : roll < 21 ? EJECT : NONE; // per thousand
    }
}
