package tests;

import client.game.GameBoard;
import common.model.ArenaMap;
import common.model.Direction;
import common.model.PlayerState;
import common.protocol.ErrorCode;
import common.protocol.ItemState;
import common.protocol.Message;
import common.protocol.MessageCodec;
import common.protocol.MsgType;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.List;
import server.lobby.RoomManager;
import server.net.ClientHandler;
import server.net.SessionRegistry;

public final class LobbySelectionTest {
    private static final String TITLE = "해안 대기실";
    private LobbySelectionTest() { }

    public static void main(String[] args) throws IOException {
        RoomManager rooms = new RoomManager();
        SessionRegistry sessions = new SessionRegistry();
        try (ServerSocket listener = new ServerSocket(0, 3, InetAddress.getLoopbackAddress());
                Peer host = Peer.open(listener, sessions, rooms, 1, "host");
                Peer guest = Peer.open(listener, sessions, rooms, 2, "guest");
                Peer third = Peer.open(listener, sessions, rooms, 3, "third")) {
            host.send(MsgType.QUICK_JOIN, TITLE);
            Message created = host.receive(MsgType.ROOM_INFO);
            int roomId = created.roomId();
            check(created.body().equals("1|1:host:true:NONE|RANDOM|" + TITLE), "Quick start creates a room with the requested title");
            guest.send(MsgType.QUICK_JOIN, "다른 제목");
            check(sharedRoomInfo(host, guest).equals("1|1:host:true:NONE,2:guest:false:NONE|RANDOM|" + TITLE),
                    "Quick start into an existing room returns its actual title without a room list");
            third.send(MsgType.ROOM_JOIN, Integer.toString(roomId));
            sharedRoomInfo(host, guest, third);

            guest.send(MsgType.READY, "true");
            guest.expectError(ErrorCode.CHARACTER_REQUIRED);
            host.send(MsgType.START, "");
            host.expectError(ErrorCode.NOT_ALL_SELECTED);
            guest.send(MsgType.ITEM_USE, "LENS");
            guest.expectError(ErrorCode.NOT_PLAYING);
            guest.send(MsgType.CHARACTER_SELECT, "UNKNOWN");
            guest.expectError(ErrorCode.INVALID_CHARACTER);

            host.send(MsgType.CHARACTER_SELECT, "CRAB");
            sharedRoomInfo(host, guest, third);
            guest.send(MsgType.CHARACTER_SELECT, "PLOVER");
            sharedRoomInfo(host, guest, third);
            guest.send(MsgType.CHARACTER_SELECT, "CRAB");
            guest.expectError(ErrorCode.CHARACTER_TAKEN);
            third.send(MsgType.CHARACTER_SELECT, "TURTLE");
            check(sharedRoomInfo(host, guest, third).contains("2:guest:false:PLOVER"),
                    "Denied selection retains the previous character");
            third.send(MsgType.CHARACTER_SELECT, "NONE");
            check(sharedRoomInfo(host, guest, third).contains("3:third:false:NONE"), "NONE releases the character");
            third.send(MsgType.CHARACTER_SELECT, "TURTLE");
            sharedRoomInfo(host, guest, third);

            guest.send(MsgType.MAP_SELECT, "FROST");
            guest.expectError(ErrorCode.NOT_HOST);
            host.send(MsgType.MAP_SELECT, "UNKNOWN");
            host.expectError(ErrorCode.INVALID_MAP);
            host.send(MsgType.MAP_SELECT, "FROST");
            check(sharedRoomInfo(host, guest, third).endsWith("|FROST|" + TITLE), "Host map is shared with every participant");
            host.send(MsgType.START, "");
            host.expectError(ErrorCode.NOT_ALL_READY);

            guest.send(MsgType.READY, "true");
            sharedRoomInfo(host, guest, third);
            guest.send(MsgType.CHARACTER_SELECT, "NONE");
            guest.expectError(ErrorCode.ALREADY_READY);
            third.send(MsgType.READY, "true");
            String ready = sharedRoomInfo(host, guest, third);
            guest.send(MsgType.START, "");
            guest.expectError(ErrorCode.NOT_HOST);
            host.send(MsgType.START, "");
            check(sharedRoomInfo(host, guest, third).equals(ready), "Final room info is delivered before game init");
            for (Peer view : List.of(host, guest, third)) {
                GameBoard board = GameBoard.parse(view.receive(MsgType.GAME_INIT).body());
                check(ArenaMap.FROST.matches(board.tiles()), "Game initializes with the selected map");
                check(board.players().stream().map(GameBoard.Player::id).toList().equals(List.of(1, 2, 3)),
                        "Game initializes with actual participants");
                Message itemState = view.receive(MsgType.ITEM_STATE);
                check(itemState.userId() == view.id() && ItemState.parse(itemState.body()).inventory().isEmpty(),
                        "Each player receives only their own inventory view");
            }
            guest.send(MsgType.ITEM_USE, "UNKNOWN");
            guest.expectError(ErrorCode.INVALID_ITEM);
            guest.send(MsgType.ITEM_USE, "LENS");
            check(GameBoard.parseState(guest.receive(MsgType.STATE).body()).players().size() == 3,
                    "Using an item with no inventory has no side effect");
            host.send(MsgType.INPUT, "UP");
            GameBoard.Player hostView = guest.receiveFacing(host.id(), Direction.UP);
            check(hostView.x() == 40 && hostView.y() == 40, "Guest sees the host turn while blocked by the wall");
            host.send(MsgType.MAP_SELECT, "TIDE");
            host.expectError(ErrorCode.ROOM_PLAYING);
            guest.send(MsgType.CHARACTER_SELECT, "MUDSKIPPER");
            guest.expectError(ErrorCode.ROOM_PLAYING);

            host.send(MsgType.BOMB, "");
            for (Peer view : List.of(host, guest, third)) {
                view.expectExplosion("EXPLODE:1:1:0:2:0:2", 1);
                GameBoard.State aftermath = GameBoard.parseState(view.receive(MsgType.STATE).body());
                check(aftermath.balloons().isEmpty() && aftermath.players().stream()
                        .anyMatch(player -> player.id() == host.id() && player.state() == PlayerState.TRAPPED),
                        "The state just after the explosion shows the trap and removes the balloon");
            }

            guest.send(MsgType.BOMB, "");
            for (Peer view : List.of(host, guest, third)) {
                view.expectExplosion("EXPLODE:13:1:0:2:2:0", 2);
                check(view.receive(MsgType.EVENT).body().equals("DEAD:1"), "The host's trap expires first");
                check(view.receive(MsgType.EVENT).body().equals("DEAD:2"), "The guest's trap expires next");
                check(view.receive(MsgType.RESULT).body().equals("WIN:3"), "All three peers see the same first result");
            }
            check(sharedRoomInfo(host, guest, third).equals(
                    "1|1:host:true:CRAB,2:guest:false:PLOVER,3:third:false:TURTLE|FROST|" + TITLE),
                    "The same players and selections return with guests unready");
            playRematch(roomId, host, guest, third);
        }
        System.out.println("Lobby selection tests passed: validation, facing, explosion, 3-player rematch and host disconnect");
    }

    private static void playRematch(int roomId, Peer host, Peer guest, Peer third) throws IOException {
        host.send(MsgType.START, "");
        host.expectError(ErrorCode.NOT_ALL_READY);
        host.send(MsgType.MAP_SELECT, "TIDE");
        check(sharedRoomInfo(host, guest, third).endsWith("|TIDE|" + TITLE), "Rematch selects a different map");
        guest.send(MsgType.READY, "true");
        sharedRoomInfo(host, guest, third);
        third.send(MsgType.READY, "true");
        String ready = sharedRoomInfo(host, guest, third);
        host.send(MsgType.START, "");
        check(sharedRoomInfo(host, guest, third).equals(ready), "Confirmed room info arrives before rematch");
        for (Peer view : List.of(host, guest, third)) {
            Message start = view.receive(MsgType.GAME_INIT);
            GameBoard initial = GameBoard.parse(start.body());
            check(start.roomId() == roomId && ArenaMap.TIDE.matches(initial.tiles()), "Same room starts on the new map");
            check(initial.players().stream().map(GameBoard.Player::id).toList().equals(List.of(1, 2, 3)),
                    "Rematch uses the same three connected players");
            Message items = view.receive(MsgType.ITEM_STATE);
            ItemState inventory = ItemState.parse(items.body());
            check(items.userId() == view.id() && inventory.inventory().isEmpty() && inventory.ground().isEmpty()
                    && !inventory.invisible() && !inventory.lensActive() && inventory.visibleLensUsers().isEmpty(),
                    "The rematch starts with a fresh item state");
            GameBoard.State state = GameBoard.parseState(view.receive(MsgType.STATE).body());
            check(state.balloons().isEmpty() && state.players().size() == 3 && state.players().stream()
                    .allMatch(player -> player.state() == PlayerState.ALIVE && player.facing() == Direction.DOWN),
                    "Players return alive and bombs and facing reset for the rematch");
        }

        host.close();
        for (Peer view : List.of(guest, third)) {
            check(view.receive(MsgType.PLAYER_LEFT).body().equals("1"), "Both guests see the disconnected host leave");
            GameBoard.State state = GameBoard.parseState(view.receive(MsgType.STATE).body());
            check(state.players().stream().filter(player -> player.state() != PlayerState.DEAD)
                    .map(GameBoard.Player::id).toList().equals(List.of(2, 3)), "Only the two connected guests remain");
        }
        guest.send(MsgType.INPUT, "LEFT");
        check(third.receiveFacing(guest.id(), Direction.LEFT).x() == 513,
                "The rematch continues and Plover moves seven pixels in its first tick");

        third.send(MsgType.ROOM_LEAVE, "");
        third.receive(MsgType.ROOM_LIST);
        check(guest.receive(MsgType.RESULT).body().equals("WIN:2"), "The game continues after the host disconnects");
        check(guest.receive(MsgType.ROOM_INFO).body().equals("2|2:guest:true:PLOVER|TIDE|" + TITLE),
                "The remaining guest becomes the new host after the match");
        third.send(MsgType.ROOM_JOIN, Integer.toString(roomId));
        sharedRoomInfo(guest, third);
        third.send(MsgType.CHARACTER_SELECT, "CRAB");
        check(sharedRoomInfo(guest, third).contains("3:third:false:CRAB"), "Disconnecting releases the player's character");
        third.send(MsgType.ROOM_LEAVE, "");
        third.receive(MsgType.ROOM_LIST);
        guest.receive(MsgType.ROOM_INFO);
        guest.send(MsgType.ROOM_LEAVE, "");
        guest.receive(MsgType.ROOM_LIST);
    }

    private static String sharedRoomInfo(Peer first, Peer... others) throws IOException {
        String info = first.receive(MsgType.ROOM_INFO).body();
        for (Peer peer : others) {
            check(peer.receive(MsgType.ROOM_INFO).body().equals(info), "Room members receive identical selections");
        }
        return info;
    }

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }

    private record Peer(Socket socket, int id, DataInputStream in, DataOutputStream out) implements AutoCloseable {
        static Peer open(ServerSocket listener, SessionRegistry sessions, RoomManager rooms, int id, String name)
                throws IOException {
            Socket socket = new Socket(InetAddress.getLoopbackAddress(), listener.getLocalPort());
            socket.setSoTimeout(3000);
            Thread handler = new Thread(new ClientHandler(listener.accept(), id, sessions, rooms));
            handler.setDaemon(true);
            handler.start();
            Peer peer = new Peer(socket, id, new DataInputStream(socket.getInputStream()),
                    new DataOutputStream(socket.getOutputStream()));
            try {
                peer.send(MsgType.LOGIN, name);
                check(peer.receive(MsgType.LOGIN_OK).body().equals(Integer.toString(id)), "Login succeeds");
                return peer;
            } catch (IOException | AssertionError error) {
                peer.close();
                throw error;
            }
        }

        void send(MsgType type, String body) throws IOException {
            MessageCodec.write(out, new Message(type, 0, id, body));
        }

        Message receive(MsgType type) throws IOException {
            for (int i = 0; i < 80; i++) {
                Message message = MessageCodec.read(in);
                if (message == null) break;
                if (message.type() == type) return message;
                if (message.type() != MsgType.STATE && message.type() != MsgType.PLAYER_LEFT
                        && message.type() != MsgType.ITEM_STATE) {
                    throw new AssertionError("Expected " + type + ", received " + message);
                }
            }
            throw new AssertionError("No " + type + " received by player " + id);
        }

        void expectError(ErrorCode code) throws IOException {
            check(receive(MsgType.ERROR).body().equals(code.body()), "Expected error " + code);
        }

        void expectExplosion(String blast, int trappedId) throws IOException {
            check(receive(MsgType.EVENT).body().startsWith("BOMB_PLACED:"),
                    "The placement cue arrives before the explosion");
            check(receive(MsgType.EVENT).body().equals(blast), "The blast reaches the crates before stopping");
            for (int i = 0; i < 2; i++) {
                check(receive(MsgType.EVENT).body().startsWith("BOX_BREAK:"), "The blast breaks both crates");
            }
            check(receive(MsgType.EVENT).body().equals("TRAPPED:" + trappedId), "The blast traps its owner");
        }

        GameBoard.Player receiveFacing(int playerId, Direction facing) throws IOException {
            for (int i = 0; i < 20; i++) {
                for (GameBoard.Player player : GameBoard.parseState(receive(MsgType.STATE).body()).players()) {
                    if (player.id() == playerId && player.facing() == facing) return player;
                }
            }
            throw new AssertionError("No STATE with the expected facing for player " + playerId);
        }

        @Override
        public void close() throws IOException {
            socket.close();
        }
    }
}
