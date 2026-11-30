package client.ui;

import common.model.ArenaMap;
import server.lobby.LobbyException;

import java.util.ArrayList;
import java.util.List;

record RoomSummary(int id, String title, int count, String status, ArenaMap map) {
    static List<RoomSummary> parseInList(String body){
        List <RoomSummary> rooms = new ArrayList<>();
        if(!body.isEmpty()) {
            for(String row : body.split(",")) {
                String [] fields = row.split(":", -1);
                if (fields.length != 5) {
                    throw new IllegalArgumentException("방 목록 형식을 확인해 주세요.");
                }
                rooms.add(new RoomSummary(Integer.parseInt(fields[0]), fields[1], Integer.parseInt(fields[2]), fields[3], ArenaMap.fromSelection(fields[4])));
            }
        }
        return List.copyOf(rooms);
    }

    @Override 
    public String toString(){
        String state = switch (status) {
            case "WAIT" -> "대기 중";
            case "PLAYING" -> "게임 중";
            default -> status;
        };
        return id + "번" + title + ", " + count + "명 " + status;
    }
}