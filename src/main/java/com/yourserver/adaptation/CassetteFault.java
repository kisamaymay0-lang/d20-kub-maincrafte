package com.yourserver.adaptation;

/** Rolls at startup and once per minute of powered playback, never per audio frame. */
enum CassetteFault {
    NONE, STOP, EJECT, BREAK;

    static CassetteFault startup(int wear, int roll, int outcome) {
        int chance = switch (wear) {
            case 0 -> 2;
            case 1 -> 5;
            case 2 -> 10;
            case 3 -> 25;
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
