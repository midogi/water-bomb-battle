package server.lobby;

import client.game.GameBoard;
import common.model.Direction;
import common.model.ItemType;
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
import java.util.Random;
import java.util.concurrent.TimeUnit;
import java.util.function.Predicate;
import server.net.ClientHandler;
import server.net.SessionRegistry;

public final class ItemVisibilitySocketTest {
    private ItemVisibilitySocketTest() { }

    public static void main(String[] args) throws Exception {
        RoomManager rooms = new RoomManager();
        SessionRegistry sessions = new SessionRegistry();
        try (ServerSocket listener = new ServerSocket(0, 3, InetAddress.getLoopbackAddress());
                Peer alpha = Peer.open(listener, rooms, sessions, 1, "alpha");
                Peer bravo = Peer.open(listener, rooms, sessions, 2, "bravo");
                Peer charlie = Peer.open(listener, rooms, sessions, 3, "charlie")) {
            alpha.send(MsgType.ROOM_CREATE, "Item visibility");
            int roomId = alpha.waitFor(MsgType.ROOM_INFO).roomId();
            bravo.join(roomId);
            charlie.join(roomId);
            alpha.send(MsgType.MAP_SELECT, "FROST");
            alpha.select("CRAB", false);
            bravo.select("PLOVER", true);
            charlie.select("TURTLE", true);
            alpha.waitFor(MsgType.ROOM_INFO, message -> message.body().contains("1:alpha:true:CRAB")
                    && message.body().contains("2:bravo:true:PLOVER")
                    && message.body().contains("3:charlie:true:TURTLE") && message.body().contains("|FROST|"));

            // 상자 순서만 고정하고 이동, 획득, 사용, 송수신은 모두 실제 경기 경로로 처리한다.
            rooms.find(roomId).startGame(alpha.id, () -> { }, new Random(0) {
                private final List<ItemType> drops = List.of(ItemType.INVISIBILITY, ItemType.LENS, ItemType.LENS, ItemType.LENS);
                private int next;

                @Override
                public int nextInt(int bound) {
                    return next < drops.size() ? drops.get(next++).ordinal() : ItemType.values().length;
                }
            });
            for (Peer viewer : List.of(alpha, bravo, charlie)) viewer.waitFor(MsgType.GAME_INIT);
            collectCornerDrops(alpha, 40, 80, Direction.RIGHT, Direction.LEFT);
            collectCornerDrops(bravo, 520, 480, Direction.LEFT, Direction.RIGHT);
            verifyVisibility(alpha, bravo, charlie);
            verifyRematch(roomId, alpha, bravo, charlie);
        }
        System.out.println("Item visibility socket tests passed: 3 viewers, icon filtering, expiration and rematch reset.");
    }

    private static void collectCornerDrops(Peer player, int cornerX, int innerX, Direction inward, Direction outward)
            throws IOException {
        player.send(MsgType.BOMB, "");
        player.moveTo(inward, position -> position.x() == innerX);
        player.moveTo(Direction.DOWN, position -> position.y() >= 80);
        player.send(MsgType.INPUT, "STOP");
        player.frame(frame -> frame.items().ground().size() == 2);

        // 유빙 순환선 양쪽 모서리에서 남쪽 상자와 가로 방향 상자를 차례로 줍는다.
        player.moveTo(Direction.DOWN, position -> position.y() >= 120);
        player.moveTo(outward, position -> position.x() == cornerX);
        player.frame(frame -> frame.heldItems() == 1);
        player.moveTo(inward, position -> position.x() == innerX);
        player.moveTo(Direction.UP, position -> position.y() == 40);
        player.send(MsgType.INPUT, inward.name());
        player.frame(frame -> frame.heldItems() == 2);
        player.send(MsgType.INPUT, "STOP");
    }

    private static void verifyVisibility(Peer alpha, Peer bravo, Peer charlie) throws IOException {
        alpha.use(ItemType.LENS);
        for (Peer viewer : List.of(alpha, bravo, charlie)) {
            viewer.frame(frame -> frame.hasEye(alpha.id) && frame.sees(alpha.id));
        }
        alpha.use(ItemType.INVISIBILITY);
        alpha.frame(frame -> frame.items().invisible() && frame.sees(alpha.id) && frame.hasEye(alpha.id));
        for (Peer viewer : List.of(bravo, charlie)) {
            viewer.frame(frame -> !frame.sees(alpha.id) && !frame.hasEye(alpha.id));
        }

        bravo.use(ItemType.LENS);
        bravo.frame(frame -> frame.items().lensActive() && frame.sees(alpha.id) && frame.hasEye(alpha.id));
        alpha.frame(frame -> frame.hasEye(bravo.id));
        charlie.frame(frame -> frame.hasEye(bravo.id) && !frame.sees(alpha.id) && !frame.hasEye(alpha.id));

        alpha.frame(frame -> frame.items().invisible() && !frame.items().lensActive() && !frame.hasEye(alpha.id));
        charlie.frame(frame -> frame.sees(alpha.id) && !frame.hasEye(alpha.id));
        alpha.frame(frame -> !frame.items().invisible());
        bravo.frame(frame -> !frame.items().lensActive() && !frame.hasEye(bravo.id));
        charlie.frame(frame -> !frame.hasEye(bravo.id) && frame.sees(alpha.id));
    }

    private static void verifyRematch(int roomId, Peer alpha, Peer bravo, Peer charlie) throws IOException {
        bravo.use(ItemType.LENS);
        bravo.frame(frame -> frame.items().lensActive() && frame.hasEye(bravo.id));
        alpha.leave();
        charlie.leave();
        check(bravo.waitFor(MsgType.RESULT).body().equals("WIN:2") && bravo.items.lensActive(),
                "The first match ends while the winner's lens is still active");

        alpha.join(roomId);
        charlie.join(roomId);
        alpha.select("CRAB", true);
        charlie.select("TURTLE", true);
        bravo.waitFor(MsgType.ROOM_INFO, message -> message.body().contains("1:alpha:true:CRAB")
                && message.body().contains("3:charlie:true:TURTLE"));
        bravo.send(MsgType.START, "");
        for (Peer viewer : List.of(alpha, bravo, charlie)) {
            check(viewer.waitFor(MsgType.GAME_INIT).roomId() == roomId, "The rematch starts in the same room");
            Frame fresh = viewer.frame(frame -> true);
            check(fresh.state().players().size() == 3 && fresh.items().ground().isEmpty()
                    && fresh.items().inventory().isEmpty() && fresh.items().visibleLensUsers().isEmpty()
                    && !fresh.items().lensActive() && !fresh.items().invisible(),
                    "The first frame of the rematch clears item effects, inventory and eye icons for everyone");
        }
    }

    private record Frame(GameBoard.State state, ItemState items) {
        boolean sees(int playerId) {
            return state.players().stream().anyMatch(player -> player.id() == playerId);
        }

        boolean hasEye(int playerId) {
            return items.visibleLensUsers().contains(playerId);
        }

        int heldItems() {
            return items.inventory().values().stream().mapToInt(Integer::intValue).sum();
        }
    }

    private static final class Peer implements AutoCloseable {
        private final Socket socket;
        private final DataInputStream input;
        private final DataOutputStream output;
        private final int id;
        private ItemState items;

        private Peer(Socket socket, int id) throws IOException {
            this.socket = socket;
            this.id = id;
            input = new DataInputStream(socket.getInputStream());
            output = new DataOutputStream(socket.getOutputStream());
        }

        static Peer open(ServerSocket listener, RoomManager rooms, SessionRegistry sessions, int id, String name)
                throws IOException {
            Socket socket = new Socket(InetAddress.getLoopbackAddress(), listener.getLocalPort());
            try {
                socket.setSoTimeout(3000);
                socket.setTcpNoDelay(true);
                Socket accepted = listener.accept();
                accepted.setTcpNoDelay(true);
                Thread worker = new Thread(new ClientHandler(accepted, id, sessions, rooms));
                worker.setDaemon(true);
                worker.start();
                Peer peer = new Peer(socket, id);
                peer.send(MsgType.LOGIN, name);
                peer.waitFor(MsgType.LOGIN_OK);
                return peer;
            } catch (IOException | AssertionError error) {
                socket.close();
                throw error;
            }
        }

        void send(MsgType type, String body) throws IOException {
            MessageCodec.write(output, new Message(type, 0, id, body));
        }

        void join(int roomId) throws IOException {
            send(MsgType.ROOM_JOIN, Integer.toString(roomId));
            check(waitFor(MsgType.ROOM_INFO).roomId() == roomId, "Player joins the expected room");
        }

        void select(String character, boolean ready) throws IOException {
            send(MsgType.CHARACTER_SELECT, character);
            if (ready) send(MsgType.READY, "true");
        }

        void use(ItemType item) throws IOException {
            send(MsgType.ITEM_USE, item.name());
        }

        void leave() throws IOException {
            send(MsgType.ROOM_LEAVE, "");
            waitFor(MsgType.ROOM_LIST);
        }

        void moveTo(Direction direction, Predicate<GameBoard.Player> target) throws IOException {
            send(MsgType.INPUT, direction.name());
            frame(frame -> frame.state().players().stream().anyMatch(player -> player.id() == id && target.test(player)));
        }

        Frame frame(Predicate<Frame> expected) throws IOException {
            Message state = await(message -> message.type() == MsgType.STATE && items != null
                    && expected.test(new Frame(GameBoard.parseState(message.body()), items)), "expected game state");
            return new Frame(GameBoard.parseState(state.body()), items);
        }

        Message waitFor(MsgType type) throws IOException {
            return waitFor(type, message -> true);
        }

        Message waitFor(MsgType type, Predicate<Message> condition) throws IOException {
            return await(message -> message.type() == type && condition.test(message), type.name());
        }

        private Message await(Predicate<Message> condition, String description) throws IOException {
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(12);
            while (System.nanoTime() < deadline) {
                Message message = MessageCodec.read(input);
                if (message == null) break;
                check(message.type() != MsgType.ERROR, "Player " + id + " received " + message.body());
                if (message.type() == MsgType.GAME_INIT) items = null;
                if (message.type() == MsgType.ITEM_STATE) {
                    check(message.userId() == id, "Each player receives their own item message");
                    items = ItemState.parse(message.body());
                }
                if (condition.test(message)) return message;
            }
            throw new AssertionError("Player " + id + " did not receive " + description);
        }

        @Override
        public void close() throws IOException {
            socket.close();
        }
    }

    private static void check(boolean condition, String description) {
        if (!condition) throw new AssertionError(description);
    }
}
