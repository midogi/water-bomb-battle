package client.net;

import java.util.Locale;
import java.util.Optional;

/** 서버가 보낸 EVENT·GAME_INIT·RESULT를 효과음 종류로 바꾼다. 실제 재생은 GameSounds가 맡는다. */
public enum SoundCue {
    GAME_START, BOMB_PLACE, EXPLODE, BOX_BREAK, TRAPPED, POP, ITEM_GET, ITEM_USE, DART, SUPPLY, WIN, LOSE, DRAW;

    /** res/sounds 안의 파일 이름. 예) BOMB_PLACE → bomb-place.wav */
    public String fileName() {
        return name().toLowerCase(Locale.ROOT).replace('_', '-') + ".wav";
    }

    /** body 예: "EXPLODE:3:4:1:1:1:1". 잘못된 이벤트는 소리 없이 무시한다. */
    public static Optional<SoundCue> fromEvent(String body, int myId) {
        String[] f = body.split(":", -1);
        try {
            return switch (f[0]) {
                case "BOMB_PLACED" -> Optional.of(BOMB_PLACE);
                case "EXPLODE" -> Optional.of(EXPLODE);
                case "BOX_BREAK" -> Optional.of(BOX_BREAK);
                case "TRAPPED" -> Optional.of(TRAPPED);
                case "DEAD" -> Optional.of(POP);
                // 남이 줍는 소리를 내면 투명 상태인 상대의 위치를 소리로 알게 되므로 내 것만 낸다.
                case "ITEM_GET" -> Integer.parseInt(f[1]) == myId ? Optional.of(ITEM_GET) : Optional.empty();
                // 다트는 DART_SHOT에서 소리를 내므로 ITEM_USED에서는 중복으로 내지 않는다.
                case "ITEM_USED" -> "DART".equals(f[2]) ? Optional.empty() : Optional.of(ITEM_USE);
                case "DART_SHOT" -> Optional.of(DART);
                case "SUPPLY_DROP" -> Optional.of(SUPPLY);
                default -> Optional.empty();
            };
        } catch (RuntimeException error) {
            return Optional.empty();
        }
    }

    /** RESULT body: "WIN:userId" 또는 "DRAW:id,id,..." */
    public static SoundCue fromResult(String body, int myId) {
        if (body.startsWith("WIN:")) return body.equals("WIN:" + myId) ? WIN : LOSE;
        return DRAW;
    }
}