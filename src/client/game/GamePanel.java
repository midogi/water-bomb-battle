package client.game;

import common.Constants;
import client.resource.Avatar;
import common.model.Direction;
import common.model.ItemType;
import common.model.PickupKind;
import common.model.PlayerState;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;
import javax.swing.AbstractAction;
import javax.swing.KeyStroke;
import java.awt.AlphaComposite;
import java.awt.Composite;
import java.awt.Color;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Dimension;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Polygon;
import java.util.Map;
import java.awt.RenderingHints;
import javax.swing.JPanel;

public final class GamePanel extends JPanel {
    private static final int TILE = Constants.TILE_SIZE;
    private static final int WIDTH = Constants.MAP_COLUMNS * TILE;
    private static final int HEIGHT = Constants.MAP_ROWS * TILE;
    private static final Color SOLID_TILE_EDGE = new Color(25, 50, 63, 105);
    private static final Color ITEM_TILE_FILL = new Color(255, 224, 102, 100);
    private static final Color ITEM_TILE_EDGE = new Color(109, 80, 24, 164);
    private static final java.awt.image.BufferedImage BALLOON = client.resource.GameImages.load("water-balloon.png");
    private static final java.awt.image.BufferedImage BUBBLE = client.resource.GameImages.load("trapped-bubble.png");
    private static final long DEFEAT_NANOS = 920_000_000L;
    private static final long BUBBLE_POP_NANOS = 280_000_000L;
    private List<GameBoard.Balloon> balloons = List.of();
    private List<ItemMarker> groundItems = List.of();
    private final List<DartFlight> darts = new ArrayList<>();
    private final List<WaterBlast> blasts = new ArrayList<>();
    private final List<String> pendingEvents = new ArrayList<>();
    private final Map<Integer, PlayerPose> poses = new java.util.HashMap<>();
    private final Map<Integer, Long> defeatStarts = new java.util.HashMap<>();
    // 32ms마다 다시 그려 걸음·물막·폭발의 중간 모습을 표시한다. 위치 갱신은 STATE가 담당하며 숨겨진 패널의 타이머는 멈춘다.
    private final javax.swing.Timer animation = new javax.swing.Timer(32, e -> {
        long now = System.nanoTime();
        darts.removeIf(dart -> dart.expired(now));
        blasts.removeIf(blast -> blast.expired(now));
        defeatStarts.values().removeIf(start -> now - start >= DEFEAT_NANOS);
        repaint();
    });
    // 실제 경기에서는 착지 후 ITEM_STATE의 바닥 목록만 그린다.
    private SupplyDrop networkSupply;
    private SupplyDrop supply;
    private long supplyTick;

    /** 프리뷰가 만든 임시 보급의 위치와 시각을 받는다. 실제 경기의 보급은 SUPPLY_DROP 이벤트로 들어온다. */
    public void showSupply(SupplyDrop drop, long tick) {
        supply = drop;
        supplyTick = tick;
        repaint();
    }
    private boolean spaceHeld;
    private MapTiles terrain;
    public record Appearance(String nickname, Avatar avatar) { }
    public record ItemMarker(int col, int row, PickupKind item) { }
    private static final Color NAME_BACKGROUND = new Color(20, 40, 50, 225);
    private static final Font NAME_FONT = new Font(Font.SANS_SERIF, Font.BOLD, 12);
    private Map<Integer, Appearance> appearances = Map.of();
    private GameBoard board;
    private static final java.awt.image.BufferedImage LENS_EYE = client.resource.GameImages.load("lens-eye.png");
    private List<Integer> lensUsers = List.of();

    /** 서버가 이 화면에 공개한 렌즈 사용자 번호를 저장한다. 게임판은 이 명단에 있는 캐릭터 위에만 눈을 그린다. */
    void setLensUsers(List<Integer> users) {
        lensUsers = List.copyOf(users);
    }

    private int myId;
    private boolean localInvisible;
    // 화살표의 끝이 (0, 0)에 오도록 그린다.
    private static final Polygon MY_ARROW = new Polygon(
            new int[] {-3, 3, 3, 8, 0, -8, -3},
            new int[] {-16, -16, -8, -8, 0, -8, -8}, 7);
    private static final Color ARROW_FILL = new Color(65, 189, 255);
    private static final Color ARROW_EDGE = new Color(16, 76, 134);

    private final List<Direction> held = new ArrayList<>();
    private final Set<KeyStroke> itemStrokes = new HashSet<>();
    private final Set<Integer> heldItemKeys = new HashSet<>();
    private final Consumer<Direction> onDirection;

    /** 방향키는 onDirection, 스페이스바는 onBomb에 연결한다. 실제 창과 프리뷰가 각자 입력을 처리할 함수를 넘겨 같은 게임판을 사용한다. */
    public GamePanel(Consumer<Direction> onDirection, Runnable onBomb) {
        this.onDirection = onDirection;
        setPreferredSize(new Dimension(WIDTH, HEIGHT));
        setFocusable(true);
        addHierarchyListener(e -> {
            if ((e.getChangeFlags() & java.awt.event.HierarchyEvent.SHOWING_CHANGED) != 0) {
                if (isShowing()) animation.start();
                else animation.stop();
            }
        });
        for (Direction direction : List.of(Direction.UP, Direction.DOWN, Direction.LEFT, Direction.RIGHT)) {
            bindKey(direction, true);
            bindKey(direction, false);
        }
        bindSpace(true, onBomb);
        bindSpace(false, onBomb);
        addFocusListener(new FocusAdapter() {
            /** 다른 창을 클릭하면 Swing이 호출한다. 이동 중이었다면 STOP을 전달해 키를 뗀 신호가 누락돼도 멈출 수 있게 한다. */
            @Override
            public void focusLost(FocusEvent event) {
                spaceHeld = false;
                heldItemKeys.clear();
                if (!held.isEmpty()) {
                    held.clear();
                    onDirection.accept(Direction.STOP);
                }
            }
        });
    }

    /** 아이템, 이동, 설치는 Ctrl 같은 보조 키를 같이 눌러도 등록한 키로 처리한다. */
    @Override protected boolean processKeyBinding(KeyStroke stroke, KeyEvent event, int condition, boolean pressed) {
        int code = stroke.getKeyCode();
        if (condition == WHEN_FOCUSED && code != KeyEvent.VK_UNDEFINED) {
            KeyStroke plain = KeyStroke.getKeyStroke(code, 0, stroke.isOnKeyRelease());
            if (code == KeyEvent.VK_SPACE || (code >= KeyEvent.VK_LEFT && code <= KeyEvent.VK_DOWN)
                    || itemStrokes.contains(plain)) {
                stroke = plain;
            }
        }
        return super.processKeyBinding(stroke, event, condition, pressed);
    }

    /** 저장한 키를 새 경기 입력에 연결하고 이전 경기의 단축키와 누름 상태를 지운다. */
    void bindItemKeys(List<Integer> bindings, Consumer<ItemType> onItem) {
        for (KeyStroke stroke : itemStrokes) {
            getInputMap(WHEN_FOCUSED).remove(stroke);
            getActionMap().remove(stroke);
        }
        itemStrokes.clear();
        heldItemKeys.clear();
        setFocusTraversalKeysEnabled(!bindings.contains(KeyEvent.VK_TAB));
        for (ItemArt art : ItemArt.values()) {
            int code = bindings.get(art.key - 1);
            boolean onPress = art.type == ItemType.DART || code == KeyEvent.VK_CONTROL
                    || code == KeyEvent.VK_SHIFT || code == KeyEvent.VK_ALT;
            bindItemKey(code, art.type, onPress, onItem);
            if (code >= KeyEvent.VK_0 && code <= KeyEvent.VK_9) {
                bindItemKey(KeyEvent.VK_NUMPAD0 + code - KeyEvent.VK_0, art.type, onPress, onItem);
            }
        }
    }

    /** 키를 길게 눌러도 한 번만 요청하도록 누름 상태가 바뀐 순간 중 지정된 시점에만 실행한다. */
    private void bindItemKey(int code, ItemType item, boolean onPress, Consumer<ItemType> onItem) {
        for (boolean released : new boolean[]{false, true}) {
            KeyStroke stroke = KeyStroke.getKeyStroke(code, 0, released);
            itemStrokes.add(stroke);
            getInputMap(WHEN_FOCUSED).put(stroke, stroke);
            getActionMap().put(stroke, new AbstractAction() {
                @Override public void actionPerformed(ActionEvent event) {
                    boolean changed = released ? heldItemKeys.remove(code) : heldItemKeys.add(code);
                    boolean activates = released ? !onPress : onPress;
                    if (changed && activates) onItem.accept(item);
                }
            });
        }
    }

    /** 생성자가 방향별로 호출한다. 예를 들어 오른쪽 키를 누르는 동작과 떼는 동작을 서로 다른 키 입력으로 등록한다. */
    private void bindKey(Direction direction, boolean pressed) {
        String key = (pressed ? "pressed " : "released ") + direction.name();
        getInputMap(WHEN_FOCUSED).put(KeyStroke.getKeyStroke(key), key);
        getActionMap().put(key, new AbstractAction() {
            /** 등록한 키 입력이 발생하면 Swing이 호출한다. 누른 키 목록을 고치고 이동 방향이 바뀐 경우에만 onDirection에 전달한다. */
            @Override
            public void actionPerformed(ActionEvent event) {
                Direction before = currentDirection();
                if (pressed && !held.contains(direction)) {
                    held.add(direction);
                } else if (!pressed) {
                    held.remove(direction);
                }
                // 가장 최근에 누른 방향을 사용하고, 같은 키의 자동 반복은 전송하지 않는다.
                Direction after = currentDirection();
                if (after != before) {
                    onDirection.accept(after);
                }
            }
        });
    }

    /** 길게 누를 때 생기는 키 반복을 걸러내고, 손을 뗐다 다시 누를 때만 새 설치 요청을 보낸다. */
    private void bindSpace(boolean pressed, Runnable onBomb) {
        String key = pressed ? "pressed SPACE" : "released SPACE";
        getInputMap(WHEN_FOCUSED).put(KeyStroke.getKeyStroke(key), key);
        getActionMap().put(key, new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent event) {
                if (pressed && !spaceHeld) onBomb.run();
                spaceHeld = pressed;
            }
        });
    }

    /** 아직 누르고 있는 키 중 마지막 방향을 반환한다. 모두 뗐으면 멈춤(STOP)을 반환한다. */
    private Direction currentDirection() {
        return held.isEmpty() ? Direction.STOP : held.get(held.size() - 1);
    }

    /** STATE를 받은 쪽에서 호출한다. 맵은 유지하고 참가자와 설치된 물풍선을 함께 교체한 뒤 Swing에 다시 그리기를 요청한다. */
    public void updateState(GameBoard.State state) {
        if (board != null) {
            if (networkSupply != null) {
                supplyTick = state.tick();
                if (networkSupply.landed(supplyTick)) networkSupply = null;
            }
            long now = System.nanoTime();
            boolean wasTrapped = board.players().stream()
                    .anyMatch(player -> player.id() == myId && player.state() == PlayerState.TRAPPED);
            // 투명화가 풀릴 때 마지막으로 보였던 좌표에서 슬쩍 이동해 보이지 않도록 기록을 지운다.
            poses.keySet().removeIf(id -> state.players().stream().noneMatch(player -> player.id() == id));
            for (GameBoard.Player player : state.players()) {
                poses.computeIfAbsent(player.id(), id -> new PlayerPose(player)).update(player, now);
            }
            board = new GameBoard(board.tiles(), state.players());
            balloons = state.balloons();
            playPendingEvents();
            if (isEnabled() && wasTrapped && !held.isEmpty() && state.players().stream()
                    .anyMatch(player -> player.id() == myId && player.state() == PlayerState.ALIVE)) {
                // 갇힌 동안 서버가 무시했던 방향을 탈출 직후 한 번 다시 보낸다.
                onDirection.accept(currentDirection());
            }
            repaint();
        }
    }

    /** 서버가 알려 준 내 투명화 상태가 바뀌면 캐릭터를 다시 그린다. */
    void setLocalInvisible(boolean invisible) {
        if (localInvisible != invisible) {
            localInvisible = invisible;
            repaint();
        }
    }

    /** ITEM_STATE의 바닥 목록으로 교체한다. 이미 주웠거나 물줄기에 사라진 아이템도 이때 화면에서 빠진다. */
    public void updateItems(List<ItemMarker> items) {
        groundItems = List.copyOf(items);
        repaint();
    }

    /** 상자 파괴, 폭발, 물방울 효과는 바로 뒤에 오는 STATE와 함께 그린다. */
    public void applyMapEvent(String body) {
        if (board != null && body.startsWith("SUPPLY_DROP:")) {
            try {
                networkSupply = SupplyDrop.parse(body);
                supplyTick = networkSupply.startTick();
            } catch (IllegalArgumentException invalid) {
                System.err.println("Invalid supply event: " + body);
            }
            return;
        }
        if (board != null && (body.startsWith("BOX_BREAK:") || body.startsWith("DART_SHOT:")
                || body.startsWith("EXPLODE:") || body.startsWith("DEAD:"))) {
            pendingEvents.add(body);
        }
    }

    /** 같은 틱의 참가자 좌표를 반영한 뒤 모아 둔 폭발·탈락 이벤트를 그 위치에서 재생한다. */
    void playPendingEvents() {
        if (pendingEvents.isEmpty()) return;
        long now = System.nanoTime();
        for (String event : pendingEvents) {
            if (event.startsWith("DART_SHOT:")) {
                addDartFlight(event, now);
            } else if (event.startsWith("BOX_BREAK:")) {
                board = board.afterEvent(event);
            } else if (event.startsWith("DEAD:")) {
                startDefeat(event, now);
            } else {
                WaterBlast blast = WaterBlast.parse(event, now);
                if (blast != null) blasts.add(blast);
            }
        }
        pendingEvents.clear();
    }

    /** DEAD 이벤트의 참가자가 현재 화면에서도 탈락 상태이면 연출 시작 시각을 기록한다. 같은 이벤트가 겹쳐도 처음 시각을 유지한다. */
    private void startDefeat(String event, long now) {
        try {
            int id = Integer.parseInt(event.substring("DEAD:".length()));
            if (board.players().stream().anyMatch(player -> player.id() == id && player.state() == PlayerState.DEAD)) {
                defeatStarts.putIfAbsent(id, now);
            }
        } catch (NumberFormatException invalid) {
            // 참가자 번호를 읽을 수 없으면 효과를 그리지 않는다.
        }
    }

    /** 여러 명이 함께 탈락하면 가장 늦게 끝나는 연출까지 남은 시간을 반환한다. MatchScreen이 결과 배지의 표시 시점을 정할 때 쓴다. */
    int remainingDefeatMillis() {
        long now = System.nanoTime();
        long remaining = defeatStarts.values().stream().mapToLong(start -> DEFEAT_NANOS - (now - start))
                .max().orElse(0);
        return (int) ((Math.max(0, remaining) + 999_999) / 1_000_000);
    }

    /** 이미 보이는 캐릭터의 위치에서 서버가 확인한 폭탄까지 그림을 이동시킨다. */
    private void addDartFlight(String body, long now) {
        String[] fields = body.split(":", -1);
        if (fields.length != 6) return;
        try {
            int shooter = Integer.parseInt(fields[1]);
            int col = Integer.parseInt(fields[2]);
            int row = Integer.parseInt(fields[3]);
            Direction direction = Direction.valueOf(fields[5]);
            if (direction == Direction.STOP || col < 0 || col >= Constants.MAP_COLUMNS || row < 0 || row >= Constants.MAP_ROWS) return;
            for (GameBoard.Player player : board.players()) {
                if (player.id() == shooter) {
                    darts.add(DartFlight.from(player, col, row, DartFlight.End.valueOf(fields[4]),
                            direction, now));
                    return;
                }
            }
        } catch (IllegalArgumentException invalid) {
            // 잘못된 연출 이벤트 하나로 게임 상태 수신을 중단하지 않는다.
        }
    }

    /** 게임이 시작될 때 초기 맵, 내 번호, 대기실의 닉네임·캐릭터 정보를 받아 첫 화면을 준비한다. */
    public void showBoard(GameBoard board, int myId, Map<Integer, Appearance> roster) {
        this.board = board;
        networkSupply = null;
        supply = null;
        poses.clear();
        for (GameBoard.Player player : board.players()) poses.put(player.id(), new PlayerPose(player));
        balloons = List.of();
        groundItems = List.of();
        blasts.clear();
        darts.clear();
        defeatStarts.clear();
        pendingEvents.clear();
        held.clear();
        spaceHeld = false;
        // 상자가 부서져도 같은 테마를 유지하도록 초기 배치에서 한 번만 그림을 고른다.
        terrain = MapTiles.forMap(CoastMap.matching(board.tiles()));
        lensUsers = List.of();
        this.myId = myId;
        // 이동할 때도 대기실에서 받은 닉네임과 캐릭터를 그대로 사용한다.
        appearances = Map.copyOf(roster);
        repaint();
    }

    /** 창이 보이거나 repaint()를 요청하면 Swing이 호출한다. 맵, 캐릭터, 이름과 화살표 순으로 겹쳐 그린다. */
    @Override
    protected void paintComponent(Graphics graphics) {
        super.paintComponent(graphics);
        if (board == null) {
            return;
        }
        Graphics2D g = (Graphics2D) graphics.create();
        try {
            double scale = Math.min((double) getWidth() / WIDTH, (double) getHeight() / HEIGHT);
            g.translate((getWidth() - WIDTH * scale) / 2, (getHeight() - HEIGHT * scale) / 2);
            g.scale(scale, scale);
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            // 맵 문자는 왼쪽 위부터 한 줄씩 들어온다.
            for (int i = 0; i < board.tiles().length(); i++) {
                int x = (i % Constants.MAP_COLUMNS) * TILE;
                int y = (i / Constants.MAP_COLUMNS) * TILE;
                char tile = board.tiles().charAt(i);
                g.drawImage(terrain.tile(tile, i % Constants.MAP_COLUMNS, i / Constants.MAP_COLUMNS),
                        x, y, TILE, TILE, null);
                if (tile == '#' || tile == 'B') {
                    g.setColor(SOLID_TILE_EDGE);
                    g.drawRect(x, y, TILE - 1, TILE - 1);
                }
            }
            for (ItemMarker item : groundItems) {
                drawItem(g, item);
            }
            // STATE에 들어온 물풍선만 표시한다. 남은 틱으로 크기를 조금 바꿔 터지기 전 박동을 표현한다.
            if (supply != null && supply.landed(supplyTick)) supply.draw(g, supplyTick);
            for (GameBoard.Balloon balloon : balloons) {
                int inset = (balloon.ticksLeft() / 4 % 2) * 2;
                g.drawImage(BALLOON, balloon.col() * TILE + inset, balloon.row() * TILE + inset,
                        TILE - 2 * inset, TILE - 2 * inset, null);
            }
            long now = System.nanoTime();
            for (WaterBlast blast : blasts) blast.draw(g, TILE, now);
            // 플레이어 좌표는 이미 픽셀 단위이므로 타일 크기를 다시 곱하지 않는다.
            for (GameBoard.Player player : board.players()) {
                Appearance appearance = appearances.get(player.id());
                Avatar avatar = appearance == null ? Avatar.NONE : appearance.avatar();
                PlayerPose pose = poses.get(player.id());
                // 캐릭터만 흐리게 그리고, 물방울과 위치 화살표에는 원래 불투명도를 사용한다.
                Composite original = g.getComposite();
                if (player.state() == PlayerState.DEAD) {
                    Long start = defeatStarts.get(player.id());
                    if (start != null && now - start < DEFEAT_NANOS) {
                        drawDefeat(g, pose, avatar, player, now - start);
                    }
                    continue;
                }
                if (localInvisible && player.id() == myId) {
                    g.setComposite(AlphaComposite.SrcOver.derive(0.45f));
                }
                pose.draw(g, avatar, player, TILE, now, isEnabled());
                g.setComposite(original);
                if (player.state() == PlayerState.TRAPPED) {
                    // 중심은 그대로 두고 가로와 세로를 반대로 늘려 물막만 일렁이게 한다.
                    int wave = (int) Math.round(2 * Math.sin((now % 850_000_000L) * 2 * Math.PI / 850_000_000L));
                    g.drawImage(BUBBLE, player.x() - 2 - wave, player.y() - 2 + wave,
                            TILE + 4 + 2 * wave, TILE + 4 - 2 * wave, null);
                }
                g.setComposite(original);
            }
            if (networkSupply != null) networkSupply.draw(g, supplyTick);
            if (supply != null && !supply.landed(supplyTick)) supply.draw(g, supplyTick);
            for (DartFlight dart : darts) dart.draw(g, now);
            // 모든 캐릭터를 먼저 그려서 이웃한 캐릭터가 닉네임을 덮지 않게 한다.
            g.setFont(NAME_FONT);
            FontMetrics metrics = g.getFontMetrics();
            for (GameBoard.Player player : board.players()) {
                if (player.state() == PlayerState.DEAD) continue;
                // 서버가 이 화면에 공개한 캐릭터만 그린다. 닉네임 또는 화살표 위에 눈을 놓는다.
                if (lensUsers.contains(player.id())) {
                    g.drawImage(LENS_EYE, player.x() + TILE / 2 - 10,
                            Math.max(0, player.y() - Math.max(18, metrics.getHeight() + 2) - 13), 20, 11, null);
                }
                if (player.id() == myId) {
                    drawMyArrow(g, player.x() + TILE / 2, player.y() - 2);
                    continue;
                }
                Appearance appearance = appearances.get(player.id());
                if (appearance == null) continue;
                int width = metrics.stringWidth(appearance.nickname()) + 8;
                int height = metrics.getHeight() + 2;
                int x = Math.max(0, Math.min(WIDTH - width, player.x() + (TILE - width) / 2));
                int y = Math.max(0, player.y() - height - 2);
                g.setColor(NAME_BACKGROUND);
                g.fillRoundRect(x, y, width, height, 8, 8);
                g.setColor(appearance.avatar().nicknameColor);
                g.drawString(appearance.nickname(), x + 4, y + metrics.getAscent() + 1);
            }
        } finally {
            g.dispose();
        }
    }

    /** 물막이 터지는 동안 몸이 옆으로 넘어지고, 누운 그림의 가로 줄이 번갈아 흐려진다. */
    private void drawDefeat(Graphics2D graphics, PlayerPose pose, Avatar avatar, GameBoard.Player player, long elapsed) {
        Graphics2D g = (Graphics2D) graphics.create();
        try {
            int x = player.x(), y = player.y();
            double fall = Math.min(1, elapsed / 340_000_000.0);
            double fade = Math.max(0, (elapsed - 340_000_000.0) / (DEFEAT_NANOS - 340_000_000.0));
            g.translate(0, TILE * 0.16 * fall);
            if (fade > 0) {
                // 화면 전체가 번쩍이지 않도록 캐릭터가 있는 영역에만 교차 주사선을 적용한다.
                java.awt.geom.Path2D stripes = new java.awt.geom.Path2D.Double();
                int offset = (int) ((elapsed / 110_000_000L) % 2) * 2;
                for (int row = -TILE; row < TILE * 2; row += 4) {
                    stripes.append(new java.awt.Rectangle(x - TILE, y + row + offset, TILE * 3, 2), false);
                }
                g.clip(stripes);
            }
            g.setComposite(AlphaComposite.SrcOver.derive((float) (1 - fade)));
            int side = player.facing() == Direction.LEFT ? -1 : 1;
            g.rotate(side * Math.PI / 2 * fall * fall, x + TILE / 2.0, y + TILE / 2.0);
            pose.draw(g, avatar, player, TILE, 0, false);
        } finally {
            g.dispose();
        }
        if (elapsed < BUBBLE_POP_NANOS) {
            Graphics2D bubble = (Graphics2D) graphics.create();
            try {
                float progress = (float) elapsed / BUBBLE_POP_NANOS;
                int inset = 2 + Math.round(4 * progress);
                bubble.setComposite(AlphaComposite.SrcOver.derive(1 - progress));
                bubble.drawImage(BUBBLE, player.x() - inset, player.y() - inset,
                        TILE + 2 * inset, TILE + 2 * inset, null);
            } finally {
                bubble.dispose();
            }
        }
    }

    private void drawItem(Graphics2D g, ItemMarker marker) {
        int x = marker.col() * TILE;
        int y = marker.row() * TILE;
        g.setColor(ITEM_TILE_FILL);
        g.fillRect(x, y, TILE, TILE);
        g.setColor(ITEM_TILE_EDGE);
        g.drawRect(x, y, TILE - 1, TILE - 1);
        int inset = 4;
        g.drawImage(SupplyDrop.image(marker.item()), x + inset, y + inset,
                TILE - 2 * inset, TILE - 2 * inset, null);
    }

    /** paintComponent가 내 캐릭터를 찾았을 때 호출한다. 전달받은 가로 중심과 높이를 기준으로 파란 화살표를 그린다. */
    private void drawMyArrow(Graphics2D graphics, int centerX, int tipY) {
        Graphics2D g = (Graphics2D) graphics.create();
        try {
            g.translate(centerX, Math.max(17, tipY));
            g.setColor(ARROW_FILL);
            g.fillPolygon(MY_ARROW);
            g.setColor(ARROW_EDGE);
            g.drawPolygon(MY_ARROW);
            g.setColor(Color.WHITE);
            g.drawLine(-1, -14, -1, -6);
        } finally {
            g.dispose();
        }
    }
}
