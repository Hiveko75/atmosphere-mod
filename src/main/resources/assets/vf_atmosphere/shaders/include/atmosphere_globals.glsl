// The two values the light on the clouds needs from the mod, filled in before the clouds are drawn.
layout(std140) uniform AtmosphereSky {
    float PolySunAngle;   // the game's sun angle in radians, minus a quarter turn
    float PolyDayTime;    // the Overworld clock in ticks (not wrapped at the end of a day)
};
