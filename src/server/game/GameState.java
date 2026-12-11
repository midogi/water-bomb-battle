package server.game;

import common.Constants;
import common.model.ArenaMap;
import common.model.CharacterType;
import common.model.Direction;
import common.model.ItemType;
import common.model.PlayerState;
import common.protocol.Message;
import common.protocol.MsgType;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Queue;
import java.util.Set;
import java.util.random.RandomGenerator;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import common.model.PickupKind;

/** 방 한 판의 맵, 플레이어, 폭탄 상태를 관리한다. */
public final class GameState {
    private static final List<GameMap.Cell> CORNERS = List.of(new GameMap.Cell(1, 1), new GameMap.Cell(13, 1),
            new GameMap.Cell(1, 11), new GameMap.Cell(13, 11));
    private static final List<GameMap.Cell> OPPOSITE_CORNERS = List.of(CORNERS.get(0), CORNERS.get(3));
    private static final int CORNER_SLIDE_LIMIT = 16;
    private static final int SIGHT_EFFECT_TICKS = 5_000 / Constants.TICK_MILLIS;
    private static final List<PickupKind> DROP_KINDS = List.of(
            ItemType.INVISIBILITY, ItemType.LENS, ItemType.NEEDLE, ItemType.DART,
            PickupKind.Upgrade.CAPACITY, PickupKind.Upgrade.STREAM, PickupKind.Upgrade.SPEED);
    public static final int SUPPLY_INTERVAL_TICKS = 15_000 / Constants.TICK_MILLIS;
    public static final int SUPPLY_FLIGHT_TICKS = 50;

    private record Supply(GameMap.Cell cell, PickupKind kind, long landAt) {

    }

    public record Participant(int userId, CharacterType character) {
    }

    public record PlayerView(int userId, int x, int y, PlayerState state, Direction facing) {
    }

    public record ItemView(Map<ItemType, Integer> inventory, boolean invisible, boolean hasLens) {
        public ItemView {
            inventory = Map.copyOf(inventory);
        }
    }

    public record Snapshot(long tick, List<PlayerView> players, List<Bomb> bombs, boolean finished,
            Map<GameMap.Cell, PickupKind> groundItems, Map<Integer, ItemView> playerItems) {
        public Snapshot {
            players = List.copyOf(players);
            bombs = List.copyOf(bombs);
            groundItems = Map.copyOf(groundItems);
            playerItems = Map.copyOf(playerItems);
        }

        public Snapshot(long tick, List<PlayerView> players, List<Bomb> bombs, boolean finished) {
            this(tick, players, bombs, finished, Map.of(), Map.of());
        }

        public boolean canSee(int viewerId, int targetId) {
            ItemView target = playerItems.get(targetId);
            ItemView viewer = playerItems.get(viewerId);
            return viewerId == targetId || target == null || !target.invisible()
                    || (viewer != null && viewer.hasLens());
        }

        /** 투명화한 캐릭터는 볼 수 있는 사람한테만 좌표를 보낸다. */
        public List<Integer> visibleLensUsers(int viewerId) {
            return players.stream().filter(p -> p.state() != PlayerState.DEAD && canSee(viewerId, p.userId()))
                    .map(PlayerView::userId).filter(id -> playerItems.containsKey(id) && playerItems.get(id).hasLens())
                    .sorted().toList();
        }

        public String stateBodyFor(int viewerId) {
            return stateBody(tick, players.stream().filter(player -> canSee(viewerId, player.userId())), bombs);
        }
    }

    private final int roomId;
    private final GameMap map;
    private final int defaultMovePixelsPerTick;
    private final RandomGenerator drops;
    private final Map<Integer, ServerPlayer> players = new LinkedHashMap<>();
    private final Map<GameMap.Cell, Bomb> bombs = new LinkedHashMap<>();
    // 설치할 때 폭탄과 겹친 플레이어는 그 칸에서 빠져나갈 수 있다.
    private final Map<GameMap.Cell, Set<Integer>> bombPassers = new HashMap<>();
    private final Map<GameMap.Cell, Long> blastStartedAt = new HashMap<>();
    private final Map<GameMap.Cell, PickupKind> groundItems = new HashMap<>();
    private long tick;
    private long nextSupplyTick = SUPPLY_INTERVAL_TICKS;
    private Supply flight;
    private boolean finished;

    public GameState(int roomId, GameMap map, List<ServerPlayer> participants, int movementPixelsPerTick) {
        this(roomId, map, participants, movementPixelsPerTick, RandomGenerator.getDefault());
    }

    public GameState(int roomId, GameMap map, List<ServerPlayer> participants, int movementPixelsPerTick,
            RandomGenerator drops) {
        if (roomId <= 0 || participants.size() < Constants.MIN_PLAYERS
                || participants.size() > Constants.MAX_PLAYERS
                || movementPixelsPerTick <= 0 || movementPixelsPerTick > Constants.TILE_SIZE) {
            throw new IllegalArgumentException("Invalid room, player count, or movement speed");
        }
        this.roomId = roomId;
        // 방마다 상태를 따로 바꿀 수 있게 맵과 플레이어를 복사한다.
        this.map = map.copy();
        this.defaultMovePixelsPerTick = movementPixelsPerTick;
        this.drops = Objects.requireNonNull(drops, "drops");
        for (ServerPlayer participant : participants) {
            ServerPlayer player = new ServerPlayer(participant.userId(), participant.x(), participant.y(),
                    participant.character);
            if (!map.canOccupy(player.x, player.y) || players.putIfAbsent(player.userId(), player) != null) {
                throw new IllegalArgumentException("Invalid spawn or duplicate userId");
            }
            for (ServerPlayer previous : players.values()) {
                if (previous != player && player.overlaps(previous)) {
                    throw new IllegalArgumentException("Overlapping spawn positions");
                }
            }
        }
    }

    public static GameState arena(int roomId, List<Integer> userIds, int movementPixelsPerTick) {
        return arena(roomId, GameMap.arena(), defaultParticipants(userIds), movementPixelsPerTick, CORNERS,
                RandomGenerator.getDefault());
    }

    public static GameState arena(int roomId, ArenaMap layout, List<Integer> userIds, int movementPixelsPerTick) {
        return arenaWithLayout(roomId, layout, defaultParticipants(userIds), movementPixelsPerTick,
                RandomGenerator.getDefault());
    }

    public static GameState arena(int roomId, ArenaMap layout, List<Participant> participants) {
        return arena(roomId, layout, participants, RandomGenerator.getDefault());
    }

    public static GameState arena(int roomId, ArenaMap layout, List<Participant> participants, RandomGenerator drops) {
        if (participants.stream().anyMatch(participant -> participant.character() == CharacterType.NONE)) {
            throw new IllegalArgumentException("Every participant must choose a character");
        }
        return arenaWithLayout(roomId, layout, participants, Constants.DEFAULT_MOVE_PIXELS_PER_TICK, drops);
    }

    private static List<Participant> defaultParticipants(List<Integer> userIds) {
        return userIds.stream().map(userId -> new Participant(userId, CharacterType.NONE)).toList();
    }

    private static GameState arenaWithLayout(int roomId, ArenaMap layout, List<Participant> participants,
            int movementPixelsPerTick, RandomGenerator drops) {
        // 둘이 시작할 때는 미리보기와 같이 대각선으로 떨어진 두 자리를 쓴다.
        List<GameMap.Cell> spawns = participants.size() == 2 ? OPPOSITE_CORNERS : CORNERS;
        return arena(roomId, GameMap.fromRows(layout.rows()), participants, movementPixelsPerTick, spawns, drops);
    }

    private static GameState arena(int roomId, GameMap map, List<Participant> participants, int movementPixelsPerTick,
            List<GameMap.Cell> spawns, RandomGenerator drops) {
        // 전달받은 참가자 순서대로 맵 모서리에 시작 위치를 잡는다.
        if (participants.size() < Constants.MIN_PLAYERS || participants.size() > spawns.size()) {
            throw new IllegalArgumentException("Expected 2 to 4 players");
        }
        List<ServerPlayer> players = new ArrayList<>();
        for (int i = 0; i < participants.size(); i++) {
            Participant participant = participants.get(i);
            GameMap.Cell cell = spawns.get(i);
            players.add(new ServerPlayer(participant.userId(), cell.col() * Constants.TILE_SIZE,
                    cell.row() * Constants.TILE_SIZE, participant.character()));
        }
        return new GameState(roomId, map, players, movementPixelsPerTick, drops);
    }

    public boolean hasPlayer(int userId) {
        return players.containsKey(userId);
    }

    public Snapshot snapshot() {
        // 다음 틱에 위치가 바뀌어도 이미 넘긴 스냅샷에는 반영되지 않는다.
        Map<Integer, ItemView> playerItems = new LinkedHashMap<>();
        for (ServerPlayer player : players.values()) {
            playerItems.put(player.userId(), new ItemView(player.items,
                    player.state == PlayerState.ALIVE && tick < player.invisibleUntil, tick < player.lensUntil));
        }
        return new Snapshot(tick, players.values().stream().map(GameState::playerView).toList(),
                List.copyOf(bombs.values()), finished, groundItems, playerItems);
    }

    private static PlayerView playerView(ServerPlayer player) {
        return new PlayerView(player.userId(), player.x, player.y, player.state, player.facing);
    }

    /** 경기 시작 때 전체 맵과 플레이어의 시작 좌표를 보낸다. */
    public Message initialMessage() {
        String positions = players.values().stream().map(player -> player.userId() + ":" + player.x + ":" + player.y)
                .collect(Collectors.joining(","));
        return message(MsgType.GAME_INIT, map.toWire() + "|" + positions);
    }

    /** 매 틱의 위치, 생존 상태, 시선 방향과 남은 폭탄 시간을 넘긴다. */
    public Message stateMessage() {
        Stream<PlayerView> views = players.values().stream().map(GameState::playerView);
        return message(MsgType.STATE, stateBody(tick, views, bombs.values()));
    }

    private static String stateBody(long tick, Stream<PlayerView> players, Collection<Bomb> bombs) {
        String positions = players
                .map(player -> player.userId() + ":" + player.x() + ":" + player.y() + ":" + player.state() + ":"
                        + player.facing())
                .collect(Collectors.joining(","));
        String bombList = bombs.stream().map(bomb -> bomb.col() + ":" + bomb.row()
                + ":" + Math.max(0, bomb.explodeAtTick() - tick)).collect(Collectors.joining(","));
        return tick + "|" + positions + "|" + bombList;
    }

    /** 입력, 이동, 아이템 사용, 설치, 폭발·탈락 순서로 한 틱을 처리한다. */
    public List<Message> step(List<GameCommand> commands) {
        if (finished) {
            return List.of();
        }
        tick++;
        List<Message> messages = new ArrayList<>();
        Set<Integer> bombRequests = new LinkedHashSet<>();
        List<GameCommand.UseItem> itemRequests = new ArrayList<>();
        for (GameCommand command : commands) {
            ServerPlayer player = players.get(command.userId());
            if (player == null) {
                continue;
            }
            if (command instanceof GameCommand.Leave && player.connected) {
                // 퇴장한 플레이어도 상태 목록에 남겨 클라이언트에 탈락 상태를 보낸다.
                player.connected = false;
                player.state = PlayerState.DEAD;
                player.direction = Direction.STOP;
                messages.add(message(MsgType.PLAYER_LEFT, Integer.toString(player.userId())));
            } else if (command instanceof GameCommand.UseItem use) {
                itemRequests.add(use);
            } else if (player.state == PlayerState.ALIVE && player.connected) {
                if (command instanceof GameCommand.Input input) {
                    // STOP이나 새 방향이 올 때까지 이 방향으로 계속 움직인다.
                    player.direction = input.direction();
                    if (input.direction() != Direction.STOP) {
                        player.facing = input.direction();
                    }
                } else if (command instanceof GameCommand.PlaceBomb) {
                    bombRequests.add(player.userId());
                }
            }
        }
        for (ServerPlayer player : players.values()) {
            move(player);
        }
        for (GameCommand.UseItem request : itemRequests) {
            useItem(players.get(request.userId()), request.item(), messages);
        }
        for (int userId : bombRequests) {
            plant(players.get(userId), messages);
        }
        explode(messages);
        supply(messages);
        trapPlayers(messages);
        resolveTrappedPlayers(messages);
        collectItems(messages);
        messages.add(stateMessage());
        // 같은 틱에 마지막 두 명이 탈락해도 무승부가 나오도록 여기서 한 번만 판정한다.
        Judge.result(players.values()).ifPresent(result -> {
            finished = true;
            messages.add(message(MsgType.RESULT, result));
        });
        return List.copyOf(messages);
    }

    private void move(ServerPlayer player) {
        if (player.state != PlayerState.ALIVE || player.direction == Direction.STOP) {
            return;
        }
        int dx = player.direction == Direction.LEFT ? -1 : player.direction == Direction.RIGHT ? 1 : 0;
        int dy = player.direction == Direction.UP ? -1 : player.direction == Direction.DOWN ? 1 : 0;
        double speed = player.moveSpeed(defaultMovePixelsPerTick);
        // 1픽셀이 안 되는 몫은 다음 이동에 더한다.
        double budget = speed + player.moveRemainder;
        int pixels = (int) budget;
        player.moveRemainder = budget - pixels;
        // 이동 속도가 높아도 중간의 벽이나 폭탄을 건너뛰지 않도록 1픽셀씩 확인한다.
        for (int pixel = 0; pixel < pixels; pixel++) {
            if (!tryMove(player, player.x + dx, player.y + dy) && !slideIntoPassage(player, dx, dy)) {
                break;
            }
        }
    }

    private boolean slideIntoPassage(ServerPlayer player, int dx, int dy) {
        int size = Constants.TILE_SIZE;
        int offLane = (dx == 0 ? player.x : player.y) % size;
        int shift = offLane <= size / 2 ? -offLane : size - offLane;
        if (shift == 0 || Math.abs(shift) > CORNER_SLIDE_LIMIT) {
            return false;
        }
        int shiftX = dx == 0 ? shift : 0;
        int shiftY = dy == 0 ? shift : 0;
        // 옆으로 맞춘 자리에서 누른 방향으로 들어갈 수 있을 때만 조금씩 밀어 준다.
        if (!canMoveTo(player, player.x + shiftX + dx, player.y + shiftY + dy)) {
            return false;
        }
        return tryMove(player, player.x + Integer.signum(shiftX), player.y + Integer.signum(shiftY));
    }

    private boolean canMoveTo(ServerPlayer player, int x, int y) {
        return map.canOccupy(x, y) && bombs.keySet().stream().noneMatch(cell -> player.overlaps(cell, x, y)
                && !bombPassers.getOrDefault(cell, Set.of()).contains(player.userId()));
    }

    private boolean tryMove(ServerPlayer player, int x, int y) {
        if (!canMoveTo(player, x, y)) {
            return false;
        }
        player.x = x;
        player.y = y;
        // 폭탄 칸을 완전히 벗어나면 다시 들어갈 수 없다.
        for (Map.Entry<GameMap.Cell, Set<Integer>> entry : bombPassers.entrySet()) {
            if (!player.overlaps(entry.getKey(), x, y)) {
                entry.getValue().remove(player.userId());
            }
        }
        return true;
    }

    private void plant(ServerPlayer player, List<Message> messages) {
        if (player.state != PlayerState.ALIVE || !player.connected) {
            return;
        }
        long active = bombs.values().stream().filter(bomb -> bomb.ownerId() == player.userId()).count();
        // 캐릭터가 여러 칸에 걸쳐 있어도 중심이 있는 칸에 폭탄을 놓는다.
        GameMap.Cell cell = centerCell(player);
        if (active >= player.bombLimit() || bombs.containsKey(cell)
                || map.tile(cell.col(), cell.row()) != '.') {
            return;
        }
        bombs.put(cell, new Bomb(player.userId(), cell.col(), cell.row(),
                player.blastRange(), tick + Constants.BOMB_FUSE_TICKS));
        Set<Integer> passers = new HashSet<>();
        for (ServerPlayer other : players.values()) {
            if (other.overlaps(cell, other.x, other.y)) {
                passers.add(other.userId());
            }
        }
        bombPassers.put(cell, passers);
        messages.add(message(MsgType.EVENT, "BOMB_PLACED:" + player.userId() + ":" + cell.col() + ":" + cell.row()));
    }

    private void explode(List<Message> messages) {
        // 같은 틱의 폭발은 모두 상자가 부서지기 전 맵으로 계산한다.
        GameMap before = map.copy();
        Queue<Bomb> pending = new ArrayDeque<>();
        for (Bomb bomb : bombs.values()) {
            if (bomb.explodeAtTick() <= tick) {
                pending.add(bomb);
            }
        }
        Set<GameMap.Cell> exploded = new HashSet<>();
        Set<GameMap.Cell> hit = new LinkedHashSet<>();
        while (!pending.isEmpty()) {
            Bomb bomb = pending.remove();
            // 여러 폭발에 걸려 큐에 중복으로 들어간 폭탄은 한 번만 터뜨린다.
            if (!exploded.add(bomb.cell())) {
                continue;
            }
            ExplosionCalc.Blast blast = ExplosionCalc.calculate(before, bomb);
            messages.add(message(MsgType.EVENT, "EXPLODE:" + bomb.col() + ":" + bomb.row()
                    + ":" + blast.up() + ":" + blast.down() + ":" + blast.left() + ":" + blast.right()));
            hit.addAll(blast.cells());
            for (GameMap.Cell cell : blast.cells()) {
                Bomb chained = bombs.get(cell);
                if (chained != null && !exploded.contains(cell)) {
                    // 예정 시간이 남았어도 연쇄에 걸리면 이번 틱에 터진다.
                    pending.add(chained);
                }
            }
        }
        for (GameMap.Cell cell : exploded) {
            bombs.remove(cell);
            bombPassers.remove(cell);
        }
        for (GameMap.Cell cell : hit) {
            blastStartedAt.put(cell, tick);
            // 바닥에 있던 아이템을 먼저 지우고, 이 폭발로 깨진 상자의 아이템을 떨어뜨린다.
            groundItems.remove(cell);
            if (map.breakBox(cell)) {
                String itemCode = dropItem(cell);
                messages.add(message(MsgType.EVENT, "BOX_BREAK:" + cell.col() + ":" + cell.row() + ":" + itemCode));
            }
        }
    }

    private void trapPlayers(List<Message> messages) {
        blastStartedAt.values().removeIf(start -> tick - start >= Constants.BLAST_ACTIVE_TICKS);
        if (blastStartedAt.isEmpty()) {
            return;
        }
        for (ServerPlayer player : players.values()) {
            if (player.state != PlayerState.ALIVE) {
                continue;
            }
            // 이동 사각형의 끝만 걸친 경우는 빼고, 물줄기가 있는 칸에 중심이 들어갔는지 본다.
            Long startedAt = blastStartedAt.get(centerCell(player));
            if (startedAt != null && startedAt >= player.escapedAtTick) {
                player.state = PlayerState.TRAPPED;
                player.direction = Direction.STOP;
                player.trappedUntil = tick + Constants.TRAPPED_TIMEOUT_TICKS;
                messages.add(message(MsgType.EVENT, "TRAPPED:" + player.userId()));
            }
        }
    }

    private String dropItem(GameMap.Cell cell){
        int roll = drops.nextInt(DROP_KINDS.size() * 2);
        if(roll >= DROP_KINDS.size()) {
            return "NONE";
        }
        PickupKind kind = DROP_KINDS.get(roll);
        groundItems.put(cell, kind);
        return kind.toString();
    }

    private void supply(List<Message> message) {
        if(flight != null && tick >= flight.landAt()) {
            groundItems.putIfAbsent(flight.cell(), flight.kind());
            flight = null;
        }
        if(flight != null || tick < nextSupplyTick) {
            return;
        }
        nextSupplyTick = tick + SUPPLY_INTERVAL_TICKS;
        List<GameMap.Cell> cells = new ArrayList<>();
        for(int row = 0; row < Constants.MAP_ROWS; row++) {
            for(int col = 0; col < Constants.MAP_COLUMNS; col++){
                GameMap.Cell cell = new GameMap.Cell(col, row);
                if(canSupplyOn(cell)){
                    cells.add(cell);
                }
            }
        }
        if(cells.isEmpty()){
            return;
        }
        GameMap.Cell cell = cells.get(drops.nextInt(cells.size()));
        PickupKind kind = DROP_KINDS.get(drops.nextInt(DROP_KINDS.size()));
        flight = new Supply(cell, kind, tick + SUPPLY_FLIGHT_TICKS);
        message.add(message(MsgType.EVENT, "SUPPLY_DROP:" + cell.col() + ":" + cell.row() + ":" + kind + ":" + tick));
    }

    private boolean canSupplyOn(GameMap.Cell cell) {
        return map.tile(cell.col(), cell.row()) == '.' 
                && !bombs.containsKey(cell)
                && !groundItems.containsKey(cell)
                && !blastStartedAt.containsKey(cell)
                && players.values().stream()
                    .noneMatch(player -> player.state != PlayerState.DEAD && centerCell(player).equals(cell));
                
    }

    private void collectItems(List<Message> messages) {
        if(groundItems.isEmpty()){
            return;
        }
        for (ServerPlayer player : players.values()){
            if(player.state != PlayerState.ALIVE) {
                continue;
            }
            GameMap.Cell cell = centerCell(player);
            PickupKind kind = groundItems.remove(cell);
            if(kind == null) {
                continue;
            }
            if(kind instanceof ItemType item) {
                player.items.merge(item, 1, Integer::sum);
            } else {
                player.upgrade((PickupKind.Upgrade) kind);
            }
            messages.add(message(MsgType.EVENT,
                "ITEM_GET:" + player.userId() + ":" + cell.col() + ":"+ cell.row() + ":" + kind));
        }
    }

    private void useItem(ServerPlayer player, ItemType item, List<Message> messages) {
        int count = player.items.getOrDefault(item, 0);
        if (count == 0 || !item.canUseIn(player.state)) {
            return;
        }
        switch (item) {
            case INVISIBILITY -> player.invisibleUntil = tick + SIGHT_EFFECT_TICKS;
            case LENS -> player.lensUntil = tick + SIGHT_EFFECT_TICKS;
            case NEEDLE -> {
                player.state = PlayerState.ALIVE;
                player.trappedUntil = 0;
                // 바늘을 쓴 뒤 이미 남아 있던 물줄기에 다시 갇히지 않게 한다.
                player.escapedAtTick = tick;
            }
            case DART -> fireDart(player, messages);
        }
        if (count == 1) {
            player.items.remove(item);
        } else {
            player.items.put(item, count - 1);
        }
        messages.add(message(MsgType.EVENT, "ITEM_USED:" + player.userId() + ":" + item));
    }

    /** 첫 벽·상자·물폭탄을 만나거나 맵 끝에 닿을 때까지 날아간다. */
    private void fireDart(ServerPlayer player, List<Message> messages) {
        GameMap.Cell origin = centerCell(player);
        int dx = player.facing == Direction.LEFT ? -1 : player.facing == Direction.RIGHT ? 1 : 0;
        int dy = player.facing == Direction.UP ? -1 : player.facing == Direction.DOWN ? 1 : 0;
        GameMap.Cell end = origin;
        String result = "MISS";
        for (int col = origin.col() + dx, row = origin.row() + dy; GameMap.inBounds(col, row); col += dx, row += dy) {
            end = new GameMap.Cell(col, row);
            if (map.tile(col, row) != '.') {
                result = "BLOCK";
                break;
            }
            Bomb bomb = bombs.get(end);
            if (bomb != null) {
                bombs.put(end, new Bomb(bomb.ownerId(), bomb.col(), bomb.row(), bomb.range(), tick));
                result = "BOMB";
                break;
            }
        }
        messages.add(message(MsgType.EVENT, "DART_SHOT:" + player.userId() + ":" + end.col() + ":"
                + end.row() + ":" + result + ":" + player.facing.name()));
    }

    private static GameMap.Cell centerCell(ServerPlayer player) {
        int size = Constants.TILE_SIZE;
        return new GameMap.Cell((player.x + size / 2) / size, (player.y + size / 2) / size);
    }

    // 방금 폭탄에 맞아 갇힌 플레이어도 이 틱의 접촉 판정에 포함한다.
    private void resolveTrappedPlayers(List<Message> messages) {
        for (ServerPlayer player : players.values()) {
            if (player.state != PlayerState.TRAPPED) {
                continue;
            }
            // 살아서 움직일 수 있는 상대와 겹치거나 갇힘 시간이 끝나면 탈락한다.
            if (tick >= player.trappedUntil || players.values().stream()
                    .anyMatch(other -> other.state == PlayerState.ALIVE && player.overlaps(other))) {
                player.state = PlayerState.DEAD;
                messages.add(message(MsgType.EVENT, "DEAD:" + player.userId()));
            }
        }
    }

    private Message message(MsgType type, String body) {
        return new Message(type, roomId, 0, body);
    }
}
