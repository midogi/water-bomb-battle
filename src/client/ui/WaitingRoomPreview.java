package client.ui;

import client.game.CoastMap;
import common.protocol.ErrorCode;
import client.game.GameBoard;
import client.game.GamePanel;
import client.game.MatchScreen;
import client.game.SupplyDrop;
import java.util.ArrayList;
import java.util.concurrent.ThreadLocalRandom;
import client.resource.Avatar;
import common.Constants;
import common.protocol.ItemState;
import common.protocol.Message;
import common.protocol.MsgType;
import java.awt.Dimension;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.swing.JFrame;
import javax.swing.JOptionPane;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import server.game.GameLoop;
import server.game.GameState;

// 두 창이 한 방을 공유한다. 모든 예시 요청은 Swing 이벤트 스레드에서 순서대로 처리한다.
public final class WaitingRoomPreview {
    private static final int ROOM_ID = 3;
    private final Map<Integer, RoomInfo.Member> members = new LinkedHashMap<>();
    private final Map<Integer, View> views = new LinkedHashMap<>();
    private int hostId = 2;
    private CoastMap selectedMap;
    private GameLoop loop;
    private Timer timer;
    private SupplyDrop supply;
    private String initialTiles;


    private final class View {
        final JFrame frame;
        final WaitingRoomPanel waiting;
        GamePanel game;
        MatchScreen match;

        /** 미리보기 참가자 한 명의 창을 만든다. 이 창에서 누른 버튼과 채팅에는 이 사람의 번호와 닉네임을 사용한다. */
        View(int id, String nickname) {
            frame = new JFrame(nickname + " · 대기실 미리보기");
            waiting = new WaitingRoomPanel((room, ready) -> setReady(id, ready),
                    room -> start(id), (room, avatar) -> select(id, avatar),
                    (room, text) -> views.values().forEach(v -> v.waiting.appendChat(nickname + "  ·  " + text)),
                    // 실제 서버의 같은 방 중계를 대신해 두 프리뷰 창의 기록에 한 번씩 추가한다.
                    (room, emoji) -> views.values().forEach(v -> v.waiting.appendEmoji(nickname, emoji)),
                    // 미리보기에는 로비가 없으므로 창을 닫는다. 아래 windowClosed에서 참가자를 정리한다.
                    room -> frame.dispose());
            frame.setDefaultCloseOperation(JFrame.DISPOSE_ON_CLOSE);
            waiting.setPreferredSize(new Dimension(760, 580));
            frame.setContentPane(waiting);
            frame.pack();
            frame.setLocationByPlatform(true);
            frame.addWindowListener(new WindowAdapter() {
                /** 참가자의 창을 닫으면 Swing이 호출한다. 해당 번호를 leave()에 알려 남은 창의 상태를 정리한다. */
                @Override
                public void windowClosed(WindowEvent e) {
                    leave(id);
                }
            });
        }
    }

    /** 현재 방장과 참가자 목록을 한 시점의 방 정보로 묶는다. publish()와 선택·시작 조건 검사에서 사용한다. */
    private RoomInfo snapshot() {
        return new RoomInfo(ROOM_ID, hostId, List.copyOf(members.values()),
                selectedMap == null ? null : selectedMap.layout(), "해안 연습방");
    }

    /** 참가자의 상태가 바뀌면 같은 방 정보를 모든 창의 showRoom()에 보내되 각 창에는 그 사람의 번호를 넘긴다. */
    private void publish() {
        RoomInfo room = snapshot();
        views.forEach((id, view) -> {
            view.waiting.showRoom(room, id);
            view.waiting.showMap(selectedMap, id == hostId ? this::selectMap : null);
        });
    }

    /** 방장이 고른 배치를 두 창에 다시 표시한다. 시작할 때도 같은 배치를 GameMap에 넘긴다. */
    private void selectMap(CoastMap map) {
        if (loop == null) {
            selectedMap = map;
            publish();
        }
    }

    /** 선택이나 준비 요청을 받아들일 수 없으면 요청한 창의 버튼 잠금을 풀고 거절 이유를 보여 준다. */
    private void reject(int id, String reason) {
        View view = views.get(id);
        view.waiting.requestFinished();
        JOptionPane.showMessageDialog(view.frame, reason);
    }

    /** 선택 버튼에서 받은 캐릭터를 다른 사람이 사용 중인지 확인한다. 선택할 수 있으면 참가자 정보를 바꾸고 두 창에 알린다. */
    private void select(int id, Avatar avatar) {
        RoomInfo.Member me = members.get(id);
        RoomInfo.Member owner = snapshot().owner(avatar);
        if (loop != null || (me.id() != hostId && me.ready())) {
            reject(id, ErrorCode.ALREADY_READY.body());
        } else if (owner != null && owner.id() != id) {
            reject(id, ErrorCode.CHARACTER_TAKEN.body());
        } else {
            // 새로운 선택을 확인한 뒤에만 기존 선택을 교체한다. NONE은 누구나 선택 가능하다.
            members.put(id, new RoomInfo.Member(id, me.nickname(), false, avatar));
            publish();
        }
    }

    /** 준비 또는 취소 버튼의 요청을 검사한 뒤 참가자의 준비 상태를 갱신하고 모든 창에 반영한다. */
    private void setReady(int id, boolean ready) {
        RoomInfo.Member me = members.get(id);
        if (loop != null || (ready && me.avatar() == Avatar.NONE)) {
            reject(id, ErrorCode.CHARACTER_REQUIRED.body());
            return;
        }
        members.put(id, new RoomInfo.Member(id, me.nickname(), ready, me.avatar()));
        publish();
    }

    /** 미리보기 시작 때 번호와 닉네임으로 참가자를 등록하고, 준비 전·캐릭터 미선택 상태로 대기실 창을 연다. */
    private void join(int id, String nickname) {
        members.put(id, new RoomInfo.Member(id, nickname, false, Avatar.NONE));
        View view = new View(id, nickname);
        views.put(id, view);
        publish();
        view.frame.setVisible(true);
    }

    /** 창이 닫히면 참가자를 제거한다. 대기 중에는 필요하면 방장을 바꾸고 마지막 창이 닫히면 게임 자원을 정리한다. */
    private void leave(int id) {
        views.remove(id);
        members.remove(id);
        if (!members.isEmpty() && id == hostId) hostId = members.keySet().iterator().next();
        if (views.isEmpty()) {
            if (timer != null) timer.stop();
            if (loop != null) loop.close();
        } else if (loop == null) {
            publish();
        } else {
            loop.playerLeft(id);
        }
    }

    /** 방장이 시작하면 한 게임 루프가 두 창의 입력을 처리한다. 매 틱의 상태·효과·최종 결과를 두 창에 전달해 같은 경기를 보여 준다. */
    private void start(int id) {
        RoomInfo room = snapshot();
        if (id != hostId || loop != null || !room.canStart()) {
            reject(id, "Only the host can start once all players have selected characters and all guests are ready.");
            return;
        }
        List<GameState.Participant> participants = room.members().stream()
                .map(member -> new GameState.Participant(member.id(), member.avatar().characterType())).toList();
        GameState state = GameState.arena(ROOM_ID, common.model.ArenaMap.forMatch(room.map()),
                participants);
        loop = new GameLoop(state, message -> { });
        GameLoop round = loop;
        GameBoard board = GameBoard.parse(state.initialMessage().body());
        supply = null;
        initialTiles = board.tiles();
        views.forEach((playerId, view) -> {
            view.game = new GamePanel(direction -> round.submit(playerId,
                    new Message(MsgType.INPUT, ROOM_ID, playerId, direction.name())),
                    () -> round.submit(playerId, new Message(MsgType.BOMB, ROOM_ID, playerId, "")));
            view.match = new MatchScreen(view.game, () -> returnToWaitingRoom(playerId),
                    item -> round.useItem(playerId, item));
            view.match.start(board, playerId, room.appearances());
            view.frame.setContentPane(view.match);
            view.frame.pack();
            view.game.requestFocusInWindow();
        });
        // 미리보기에서는 한 타이머가 게임을 진행하고 같은 위치 정보를 두 창에 전달한다.
        timer = new Timer(Constants.TICK_MILLIS, e -> {
            for (Message message : loop.advanceOneTick()) {
                if (message.type() == MsgType.STATE) {
                    updateGame(round.snapshot());
                } else if (message.type() == MsgType.EVENT) {
                    views.values().forEach(view -> view.match.applyEvent(message.body()));
                } else if (message.type() == MsgType.PLAYER_LEFT) {
                    int leaver = Integer.parseInt(message.body());
                    views.values().forEach(view -> view.match.playerLeft(leaver));
                } else if (message.type() == MsgType.RESULT) {
                    views.values().forEach(view -> view.match.finish(message.body()));
                    timer.stop();
                    loop.close();
                    loop = null;
                    // 다음 판은 다시 준비하되, 선택했던 캐릭터와 방장은 유지한다.
                    members.replaceAll((idKey, member) -> new RoomInfo.Member(idKey, member.nickname(), false, member.avatar()));
                    publish();
                    views.values().forEach(view -> view.match.waitingRoomReady());
                }
            }
        });
        timer.start();
    }

    /** 같은 경기라도 투명화와 렌즈 때문에 보이는 상대가 달라서 각 창의 사용자 번호로 상태를 가져온다. */
    private void updateGame(GameState.Snapshot snapshot) {
        updatePreviewSupply(snapshot);
        var ground = snapshot.groundItems().entrySet().stream()
                .map(entry -> new ItemState.GroundItem(entry.getKey().col(), entry.getKey().row(), entry.getValue()))
                .toList();
        views.forEach((id, view) -> {
            var items = snapshot.playerItems().get(id);
            view.match.updateState(GameBoard.parseState(snapshot.stateBodyFor(id)),
                    new ItemState(ground, items.inventory(), items.invisible(), items.hasLens(), snapshot.visibleLensUsers(id)));
        });
    }

    /** 프리뷰 전용 보급 연출은 두 창에 같은 착지 칸을 전달한다. 실제 접속 시에는 서버의 SUPPLY_DROP을 쓴다. */
    private void updatePreviewSupply(GameState.Snapshot state) {
        int tile = Constants.TILE_SIZE;
        if (supply == null && state.tick() % 160 == 30) {
            var cells = new ArrayList<server.game.GameMap.Cell>();
            for (int i = 0; i < initialTiles.length(); i++) {
                if (initialTiles.charAt(i) != '.') continue;
                var cell = new server.game.GameMap.Cell(i % Constants.MAP_COLUMNS, i / Constants.MAP_COLUMNS);
                if (!state.groundItems().containsKey(cell)
                        && state.bombs().stream().noneMatch(b -> b.col() == cell.col() && b.row() == cell.row())) {
                    cells.add(cell);
                }
            }
            if (!cells.isEmpty()) {
                var random = ThreadLocalRandom.current();
                var cell = cells.get(random.nextInt(cells.size()));
                var kinds = common.model.PickupKind.Upgrade.values();
                supply = new SupplyDrop(cell.col(), cell.row(), kinds[random.nextInt(kinds.length)], state.tick());
            }
        }
        if (supply != null && supply.landed(state.tick())) {
            for (var player : state.players()) {
                if (player.state() == common.model.PlayerState.ALIVE
                        && (player.x() + tile / 2) / tile == supply.col()
                        && (player.y() + tile / 2) / tile == supply.row()) {
                    View view = views.get(player.userId());
                    if (view != null) view.match.showPickup(supply.kind());
                    supply = null;
                    break;
                }
            }
        }
        for (View view : views.values()) view.game.showSupply(supply, state.tick());
    }

    /** 창과 방 참가 정보는 그대로 두고 이 참가자만 대기실로 이동한다. 도중 복귀는 이번 경기에서만 기권한다. */
    private void returnToWaitingRoom(int id) {
        View view = views.get(id);
        if (loop != null) loop.playerLeft(id);
        view.waiting.requestFinished();
        view.frame.setContentPane(view.waiting);
        view.frame.pack();
        publish();
    }

    /** 서버 없이 대기실을 확인하는 시작점이다. 물방울과 파랑의 두 창을 열어 선택·준비 결과를 비교할 수 있게 한다. */
    public static void main(String[] args) {
        SwingUtilities.invokeLater(() -> {
            javax.swing.JComponent.setDefaultLocale(java.util.Locale.KOREAN);
            WaitingRoomPreview preview = new WaitingRoomPreview();
            preview.join(1, "물방울");
            preview.join(2, "파랑");
        });
    }
}
