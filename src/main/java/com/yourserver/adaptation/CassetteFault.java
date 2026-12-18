package com.yourserver.adaptation;

/** Rolls at startup and once per minute of powered playback, never per audio frame. */
enum CassetteFault {
    NONE, STOP, EJECT, BREAK;

    static CassetteFault startup(int wear, int roll, int outcome) {
        if (roll >= wear * 2) return NONE; // 0/2/4/6 percent
        return outcome < 75 ? STOP : outcome < 99 ? EJECT : BREAK;
    }

    static CassetteFault running(int wear, int roll) {
        if (wear != 3) return NONE;
        return roll < 1 ? BREAK : roll < 21 ? EJECT : NONE; // per thousand
    }
}
