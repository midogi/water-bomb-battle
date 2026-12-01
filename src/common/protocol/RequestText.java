package common.protocol;

/** 닉네임과 방 제목은 목록의 구분 문자를 사용할 수 없다. */
public final class RequestText {
    public static final int MAX_NICKNAME_LENGTH = 12;
    public static final int MAX_ROOM_TITLE_LENGTH = 20;
    public static final int MAX_CHAT_LENGTH = 100;

    private RequestText() { }

    public static boolean isNickname(String nickname) {
        return isLabel(nickname, MAX_NICKNAME_LENGTH);
    }

    public static boolean isRoomTitle(String title) {
        return isLabel(title, MAX_ROOM_TITLE_LENGTH);
    }

    private static boolean isLabel(String text, int limit) {
        return !text.isEmpty() && text.length() <= limit
                && text.indexOf('|') < 0 && text.indexOf(':') < 0 && text.indexOf(',') < 0;
    }
}
