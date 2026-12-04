package server.lobby;

import java.util.Map;
import java.util.StringJoiner;
import java.util.TreeMap;
import common.Constants;
import server.net.UserSession;
import common.protocol.ErrorCode;
import common.protocol.RequestText;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;


public final class RoomManager {
    private final Map<Integer, Room> rooms = new TreeMap<>();
    private int nextRoomId = 1;

    public synchronized Room create(String title, UserSession host) throws LobbyException {
        if(host.roomId() != Constants.LOBBY_ROOM_ID) {
            throw new LobbyException(ErrorCode.ALREADY_IN_ROOM);
        }
        String name = title.strip();
        if (!RequestText.isRoomTitle(name)) {
            throw new LobbyException(ErrorCode.INVALID_TITLE);
            }
        Room room = new Room(nextRoomId++, name, host);
        rooms.put(room.id(), room);
        return room;        
    }

    public synchronized Room join(int roomId, UserSession session) throws LobbyException {
        if(session.roomId() != Constants.LOBBY_ROOM_ID) {
            throw new LobbyException(ErrorCode.ALREADY_IN_ROOM);
        }
        Room room = rooms.get(roomId);
        if(room == null) {
            throw new LobbyException(ErrorCode.ROOM_NOT_FOUND);
        }
        room.add(session);
        return room;
    }

    public synchronized Room quickJoin(UserSession session, String fallbackTitle) throws LobbyException {
        if(session.roomId() != Constants.LOBBY_ROOM_ID) {
            throw new LobbyException(ErrorCode.ALREADY_IN_ROOM);
        }
        List<Room> candidates = new ArrayList<>();
        for(Room room :  rooms.values()){
            if(room.canJoin()) {
                candidates.add(room);
            }
        }
        Collections.shuffle(candidates);
            for(Room room : candidates) {
                try {
                    room.add(session);
                    return room;
                } catch (LobbyException busy){
                    //확인한 직후 경기가 시작됐을 수 있으므로 다음 후보로 넘어간다.
                }
            }
            return create(fallbackTitle, session);
        }

    public synchronized Room leave(UserSession session) {
       Room room = rooms.get(session.roomId());
       if(room == null){
        return null;
       }
       room.remove(session);
       if(room.isEmpty()){
        room.close();
        rooms.remove(room.id());
        if(rooms.isEmpty()){
            nextRoomId = 1;
        }
       }
       return room;
    }
    /** 방 목록을 잡은 채 처리해 대상이 동시에 나가거나 다른 방에 들어가는 요청과 섞이지 않게 한다. */
    public synchronized UserSession kick(UserSession requester, int targetId) throws LobbyException {
        Room room = rooms.get(requester.roomId());
        if (room == null) {
            throw new LobbyException(ErrorCode.NOT_IN_ROOM);
        }
        return room.kick(requester.userId(), targetId);
    }

    public synchronized Room find(int roomId) {
        return rooms.get(roomId);
    }

    public synchronized String listBody() {
        StringJoiner list = new StringJoiner(",");
        for ( Room room : rooms.values()) {
            list.add(room.listEntry());
        }
        return list.toString();
    }
}
