package common.model;

import common.Constants;

public enum CharacterType {
    NONE(Constants.DEFAULT_BOMB_LIMIT, Constants.DEFAULT_BOMB_RANGE, Constants.DEFAULT_MOVE_PIXELS_PER_TICK),
    MUDSKIPPER(3, 3, 5),
    CRAB(4, 3, 4),
    PLOVER(2, 3, 6),
    TURTLE(3, 4, 4);

    private final int bombLimit;
    private final int blastRange;
    private final int movePixelsPerTick;

    CharacterType(int bombLimit, int blastRange, int movePixelsPerTick) {
        this.bombLimit = bombLimit;
        this.blastRange = blastRange;
        this.movePixelsPerTick = movePixelsPerTick;
    }

    public int bombLimit() {
        return bombLimit;
    }

    public int blastRange() {
        return blastRange;
    }

    public int movePixelsPerTick() {
        return movePixelsPerTick;
    }
}
