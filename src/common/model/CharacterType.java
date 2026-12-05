package common.model;

import common.Constants;

public enum CharacterType {
    NONE(Constants.DEFAULT_BOMB_LIMIT, Constants.DEFAULT_BOMB_RANGE, Constants.DEFAULT_MOVE_PIXELS_PER_TICK),
    MUDSKIPPER(3, 3, 5),
    CRAB(4, 3, 4),
    PLOVER(2, 3, 6),
    TURTLE(3, 4, 4);

    private static final double MOVE_SPEED_MULTIPLIER = 1.25;

    private final int bombLimit;
    private final int blastRange;
    private final double movePixelsPerTick;

    CharacterType(int bombLimit, int blastRange, int baseMovePixelsPerTick) {
        this.bombLimit = bombLimit;
        this.blastRange = blastRange;
        this.movePixelsPerTick = baseMovePixelsPerTick * MOVE_SPEED_MULTIPLIER;
    }

    public int bombLimit() {
        return bombLimit;
    }

    public int blastRange() {
        return blastRange;
    }

    public double movePixelsPerTick() {
        return movePixelsPerTick;
    }
}
