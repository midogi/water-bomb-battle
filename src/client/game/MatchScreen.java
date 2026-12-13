package client.game;

import client.resource.GameImages;
import common.Constants;
import common.model.ItemType;
import common.model.PickupKind;
import common.model.PlayerState;
import common.protocol.ItemState;
import java.awt.*;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.List;
import java.awt.event.KeyEvent;
import java.util.function.Consumer;
import javax.swing.*;

/** 실제 접속과 두 창 프리뷰가 공유하는 경기 화면. 맵 그리기는 GamePanel에 맡긴다. */
public final class MatchScreen extends JPanel {
    private static final ImageIcon WIN = new ImageIcon(GameImages.load("result-win.png"));
    private static final ImageIcon LOSE = new ImageIcon(GameImages.load("result-lose.png"));
    private static final ImageIcon DRAW = new ImageIcon(GameImages.load("result-draw.png"));
    private final JPanel outcome = new JPanel();
    private final GamePanel board;
    private static final String CONTROLS = "방향키 이동 · Space 설치";
    // ITEM_STATE에는 강화 단계와 만료 틱이 없다. 표시 기준은 서버의
    // ServerPlayer.MAX_UPGRADES와 GameState.SIGHT_EFFECT_TICKS에 맞춘다.
    private static final int MAX_UPGRADES = 3;
    private static final int SIGHT_TICKS = 5000 / Constants.TICK_MILLIS;
    private static final Color ACTIVE_SLOT = new Color(255, 231, 132);
    private static final Color NORMAL_SLOT = new Color(242, 249, 245);
    private final JLabel pickupHint = new JLabel(CONTROLS);
    private final Map<PickupKind.Upgrade, JLabel> upgradeLabels = new EnumMap<>(PickupKind.Upgrade.class);
    private final Map<PickupKind.Upgrade, Integer> upgrades = new EnumMap<>(PickupKind.Upgrade.class);
    private final Map<ItemType, Long> effectEnds = new EnumMap<>(ItemType.class);
    private long currentTick;
    private long pickupUntil;
    private final JLabel trapHint = new JLabel();
    private final CardLayout hintLayout = new CardLayout();
    private final JPanel hints = new JPanel(hintLayout);
    private long trappedUntil;
    private final JLabel result = new JLabel("", SwingConstants.CENTER);
    private final JPanel members = new JPanel();
    private final Map<Integer, JLabel> statuses = new LinkedHashMap<>();
    private final java.util.Set<Integer> departed = new java.util.HashSet<>();
    private final Map<ItemType, JLabel> itemSlots = new EnumMap<>(ItemType.class);
    private final JButton leave = new JButton(new ImageIcon(GameImages.load("result-leave.png")));
    private final Timer outcomeTimer = new Timer(0, e -> showOutcome());
    private final Consumer<ItemType> onItem;
    private List<Integer> itemKeys = ItemKeys.DEFAULTS;
    private Map<ItemType, Integer> inventory = Map.of();
    private PlayerState myState;
    private boolean invisible;
    private boolean lensActive;
    private boolean finished;
    private int myId;

    /** 맵 위에는 투명한 결과 배지를, 배지 바로 아래에는 대기실 복귀 버튼을 배치한다. 버튼으로 돌아갈 화면은 호출자가 onLeave로 정한다. */
    public MatchScreen(GamePanel board, Runnable onLeave) {
        this(board, onLeave, null);
    }

    public MatchScreen(GamePanel board, Runnable onLeave, Consumer<ItemType> onItem) {
        super(new BorderLayout());
        this.board = board;
        this.onItem = onItem;
        outcomeTimer.setRepeats(false);
        board.setLayout(new GridBagLayout());
        // 배지와 버튼을 한 묶음으로 배치해 창 크기가 바뀌어도 서로 붙어 있게 한다.
        outcome.setOpaque(false);
        outcome.setLayout(new BoxLayout(outcome, BoxLayout.Y_AXIS));
        result.setAlignmentX(Component.CENTER_ALIGNMENT);
        leave.setAlignmentX(Component.CENTER_ALIGNMENT);
        leave.setContentAreaFilled(false);
        leave.setOpaque(false);
        leave.setBorder(BorderFactory.createEmptyBorder(2, 4, 2, 4));
        leave.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        leave.setToolTipText("대기실로 돌아가기");
        leave.getAccessibleContext().setAccessibleName("나가기");
        outcome.add(result);
        outcome.add(Box.createVerticalStrut(5));
        outcome.add(leave);
        outcome.setVisible(false);
        board.add(outcome);
        add(board, BorderLayout.CENTER);

        JPanel side = new JPanel(new BorderLayout(0, 10));
        side.setPreferredSize(new Dimension(156, 0));
        side.setBackground(new Color(227, 242, 236));
        side.setBorder(BorderFactory.createEmptyBorder(14, 8, 12, 8));
        JLabel title = new JLabel("참가자");
        title.setFont(title.getFont().deriveFont(Font.BOLD, 17f));
        side.add(title, BorderLayout.NORTH);
        members.setLayout(new BoxLayout(members, BoxLayout.Y_AXIS));
        members.setOpaque(false);
        side.add(members, BorderLayout.CENTER);
        JPanel bottom = new JPanel(new BorderLayout());
        bottom.setOpaque(false);
        if (onItem != null) {
            JPanel inventory = new JPanel(new GridLayout(0, 1, 0, 3));
            inventory.setOpaque(false);
            inventory.add(createUpgradeRow());

            pickupHint.setFont(pickupHint.getFont().deriveFont(11f));
            trapHint.setFont(pickupHint.getFont().deriveFont(Font.BOLD));
            trapHint.setForeground(new Color(155, 49, 35));
            hints.setOpaque(false);
            hints.add(pickupHint, "pickup");
            hints.add(trapHint, "trap");
            inventory.add(hints);
            for (ItemArt art : ItemArt.values()) {
                JLabel slot = new JLabel("", art.slotIcon, SwingConstants.LEADING);
                slot.setOpaque(true);
                slot.setBackground(NORMAL_SLOT);
                slot.setBorder(BorderFactory.createEmptyBorder(1, 4, 1, 2));
                slot.setToolTipText(art.type == ItemType.NEEDLE ? "물방울에 갇혔을 때 사용" : "움직일 수 있을 때 사용");
                itemSlots.put(art.type, slot);
                inventory.add(slot);

            }
            bottom.add(inventory, BorderLayout.CENTER);
        }
        side.add(bottom, BorderLayout.SOUTH);
        add(side, BorderLayout.EAST);
        leave.addActionListener(e -> {
            leave.setEnabled(false);
            board.setEnabled(false);
            refreshInventory();
            onLeave.run();
        });
    }

    /** 바닥 아이템과 같은 그림 옆에 이번 경기에서 얻은 강화 단계만 표시한다. */
    private JPanel createUpgradeRow() {
        JPanel row = new JPanel(new GridLayout(1, 3));
        row.setOpaque(false);
        for (PickupKind.Upgrade kind : PickupKind.Upgrade.values()) {
            Image icon = SupplyDrop.image(kind).getScaledInstance(19, 19, Image.SCALE_SMOOTH);
            JLabel label = new JLabel("+0", new ImageIcon(icon), SwingConstants.CENTER);
            label.setIconTextGap(2);
            label.setToolTipText(SupplyDrop.label(kind));
            upgradeLabels.put(kind, label);
            row.add(label);
        }
        return row;
    }

    /** 경기 시작 때와 획득 안내가 끝났을 때 같은 칸에 기본 조작법을 보여 준다. */
    private void showControls() {
        pickupUntil = 0;
        pickupHint.setText(CONTROLS);
        pickupHint.setIcon(null);
    }

    /** 새 경기의 시작 명단으로 카드와 입력 상태를 초기화한다. 좌표가 올 때마다 카드를 다시 만들 필요는 없다. */
    public void start(GameBoard initial, int myId, Map<Integer, GamePanel.Appearance> appearances) {
        clearTrapHint();
        showControls();
        upgrades.clear();
        upgradeLabels.values().forEach(label -> label.setText("+0"));
        currentTick = 0;
        effectEnds.clear();
        this.myId = myId;
        if (onItem != null) applyItemKeys(ItemKeys.load());
        finished = false;
        outcomeTimer.stop();
        outcome.setVisible(false);
        leave.setEnabled(false);
        board.setEnabled(true);
        myState = null;
        statuses.clear();
        departed.clear();
        members.removeAll();
        for (GameBoard.Player player : initial.players()) {
            if (player.id() == myId) myState = player.state();
            GamePanel.Appearance look = appearances.get(player.id());
            String name = look == null ? "참가자 " + player.id() : look.nickname();
            JLabel nickname = new JLabel();
            nickname.putClientProperty("html.disable", true);
            nickname.setText(name);
            nickname.setToolTipText(nickname.getText());
            JPanel card = new JPanel(new BorderLayout(4, 2));
            card.setMaximumSize(new Dimension(Integer.MAX_VALUE, 58));
            card.setBorder(BorderFactory.createEmptyBorder(4, 4, 4, 4));
            if (look != null && look.avatar().image != null) {
                Image portrait = look.avatar().image.getScaledInstance(30, 30, Image.SCALE_SMOOTH);
                card.add(new JLabel(new ImageIcon(portrait)), BorderLayout.WEST);
            }
            card.add(nickname, BorderLayout.CENTER);
            JLabel status = new JLabel(stateName(player.state()));
            statuses.put(player.id(), status);
            card.add(status, BorderLayout.SOUTH);
            members.add(card);
            members.add(Box.createVerticalStrut(4));
        }
        members.revalidate();
        members.repaint();
        board.showBoard(initial, myId, appearances);
        updateInventory(Map.of(), false, false);
    }

    /** 같은 방에 전달된 이벤트에서 내 획득·사용만 골라 표시하고, 폭발 등 공통 연출은 게임판에 넘긴다. */
    public void applyEvent(String body) {
        if (finished) return;
        if (body.startsWith("ITEM_GET:")) {
            String[] fields = body.split(":", -1);
            try {
                if (fields.length == 5 && Integer.parseInt(fields[1]) == myId) {
                    PickupKind kind = PickupKind.parse(fields[4]);
                    // 상자와 보급 모두 ITEM_GET 한 건에 한 번만 센다. 상한에서도 획득 이벤트는 온다.
                    if (kind instanceof PickupKind.Upgrade upgrade && upgradeLabels.containsKey(upgrade)) {
                        int level = Math.min(MAX_UPGRADES, upgrades.getOrDefault(upgrade, 0) + 1);
                        upgrades.put(upgrade, level);
                        upgradeLabels.get(upgrade).setText("+" + level);
                    }
                    showPickup(kind);
                }
            } catch (IllegalArgumentException invalid) {
                System.err.println("Invalid pickup event: " + body);
            }
        } else if (body.startsWith("ITEM_USED:" + myId + ":")) {
            // 같은 효과를 다시 쓰면 활성 여부는 그대로다. 다음 STATE에서 새 만료 틱을 계산한다.
            if (body.endsWith(":INVISIBILITY")) effectEnds.remove(ItemType.INVISIBILITY);
            if (body.endsWith(":LENS")) effectEnds.remove(ItemType.LENS);
        } else {
            board.applyMapEvent(body);
        }
    }

    /** 내 참가자 번호로 획득이 확정되면 오른쪽 명단 아래에 아이템 이름과 그림을 표시한다. */
    public void showPickup(PickupKind kind) {
        pickupUntil = currentTick + 1500 / Constants.TICK_MILLIS;
        pickupHint.setText(SupplyDrop.label(kind) + " 획득");
        pickupHint.setIcon(new ImageIcon(SupplyDrop.image(kind).getScaledInstance(20, 20, Image.SCALE_SMOOTH)));
    }

    /** 서버가 알려 준 내 수량과 효과를 같은 시점에 반영해 캐릭터의 투명도와 슬롯 표시를 맞춘다. */
    public void updateInventory(Map<ItemType, Integer> inventory, boolean invisible, boolean lensActive) {
        this.inventory = Map.copyOf(inventory);
        this.invisible = invisible;
        board.setLocalInvisible(invisible);
        this.lensActive = lensActive;
        refreshInventory();
    }

    /** 서버 틱을 초로 올림해 마지막 한 틱도 1초로 표시한다. 실제 종료 판정은 서버가 한다. */
    private long remainingSeconds(long endTick) {
        long millis = Math.max(0, endTick - currentTick) * Constants.TICK_MILLIS;
        return (millis + 999) / 1000;
    }

    /** 마지막 아이템을 써서 수량이 0이어도 효과가 유지되는 동안은 슬롯을 강조한다. */
    private void refreshInventory() {
        for (var entry : itemSlots.entrySet()) {
            ItemArt art = ItemArt.forType(entry.getKey());
            int count = inventory.getOrDefault(art.type, 0);
            boolean active = !finished && myState != PlayerState.DEAD &&
                    ((art.type == ItemType.INVISIBILITY && invisible)
                    || (art.type == ItemType.LENS && lensActive));
            JLabel slot = entry.getValue();
            String text = KeyEvent.getKeyText(itemKeys.get(art.key - 1)) + "  " + art.name + " ×" + count;
            if (active) {
                long end = effectEnds.computeIfAbsent(art.type, key -> currentTick + SIGHT_TICKS);
                // 추정 시간이 먼저 끝나도 서버가 효과 해제를 보낼 때까지 사용 중으로 유지한다.
                long seconds = remainingSeconds(end);
                text += seconds > 0 ? " · " + seconds + "초" : " · 사용 중";
            } else {
                effectEnds.remove(art.type);
            }
            slot.setText(text);
            slot.setBackground(active ? ACTIVE_SLOT : NORMAL_SLOT);
            boolean usable = canUseItem(art.type);
            // 바늘은 갇히기 전에도 보유량이 보여야 한다. 실제 사용 키에는 상태 검사를 유지한다.
            slot.setEnabled(active || (art.type == ItemType.NEEDLE ? count > 0 : usable));
        }
    }

    /** 게임판 입력을 서버에 보내기 전에 경기 종료 여부, 내 생존·갇힘 상태와 해당 아이템 수량을 확인한다. */
    private boolean canUseItem(ItemType type) {
        return board.isEnabled() && !finished && type.canUseIn(myState) && inventory.getOrDefault(type, 0) > 0;
    }

    /** 경기 시작 시 설정을 다시 읽어 이전 키를 지우고 슬롯과 입력에 같은 값을 사용한다. */
    void applyItemKeys(List<Integer> binding) {
        itemKeys = List.copyOf(binding);
        board.bindItemKeys(itemKeys, item -> {
            if (canUseItem(item)) onItem.accept(item);
        });
    }

    private static String stateName(PlayerState state) {
        return switch (state) {
            case ALIVE -> "생존";
            case TRAPPED -> "물방울에 갇힘";
            case DEAD -> "탈락";
        };
    }

    /** 퇴장 직후 서버가 같은 사람을 DEAD로 보내도 카드에는 퇴장 사유를 유지한다. */
    public void playerLeft(int playerId) {
        JLabel label = statuses.get(playerId);
        if (finished || label == null) return;
        departed.add(playerId);
        label.setText("퇴장");
    }

    /** 서버가 확정한 참가자 상태를 명단과 게임판에 함께 반영한다. 종료 후에는 최종 결과를 유지한다. */
    public void updateState(GameBoard.State state) {
        updateState(state, null);
    }

    /** ITEM_STATE는 내용이 바뀔 때만 도착한다. null이면 기존 수량과 효과를 유지하고 시간만 갱신한다. */
    public void updateState(GameBoard.State state, ItemState itemChanges) {
        if (finished) return;
        currentTick = state.tick();
        if (pickupUntil > 0 && currentTick >= pickupUntil) showControls();
        PlayerState previous = myState;
        myState = null;
        for (GameBoard.Player player : state.players()) {
            if (player.id() == myId) myState = player.state();
            JLabel label = statuses.get(player.id());
            if (label != null && !departed.contains(player.id())) label.setText(stateName(player.state()));
        }
        if (itemChanges != null) {
            board.setLensUsers(itemChanges.visibleLensUsers());
            board.updateItems(itemChanges.ground().stream()
                    .map(item -> new GamePanel.ItemMarker(item.col(), item.row(), item.type())).toList());
            updateInventory(itemChanges.inventory(), itemChanges.invisible(), itemChanges.lensActive());
        } else if (myState != previous || invisible || lensActive) {
            // 소지품이 그대로여도 STATE의 틱은 계속 진행된다.
            refreshInventory();
        }
        if (myState == PlayerState.TRAPPED) {
            updateTrapHint();
        } else if (previous == PlayerState.TRAPPED) {
            clearTrapHint();
        }
        board.updateState(state);
    }

    /** 처음 갇힌 STATE부터 서버 틱으로 남은 시간을 센다. 탈출과 탈락은 서버가 보낸 상태로만 판단한다. */
    private void updateTrapHint() {
        if (trappedUntil == 0) {
            trappedUntil = currentTick + Constants.TRAPPED_TIMEOUT_TICKS;
            hintLayout.show(hints, "trap");
        }
        String time = remainingSeconds(trappedUntil) + "초 · ";
        if (inventory.getOrDefault(ItemType.NEEDLE, 0) == 0) {
            trapHint.setText(time + "바늘 없음");
            return;
        }
        // 기본 키를 바꾼 사용자도 실제 슬롯에 지정한 키로 탈출할 수 있게 안내한다.
        String key = KeyEvent.getKeyText(itemKeys.get(ItemArt.PIN.key - 1));
        String text = time + "[" + key + "] 바늘로 탈출";
        if (trapHint.getFontMetrics(trapHint.getFont()).stringWidth(text) > 140) {
            text = time + "[" + key + "] 탈출";
        }
        trapHint.setText(text);
    }

    /** 바늘로 빠져나오거나 경기가 끝나면 기존 아이템 획득 안내를 다시 보여 준다. */
    private void clearTrapHint() {
        trappedUntil = 0;
        hintLayout.show(hints, "pickup");
    }

    /** WIN은 승자의 사용자 번호를 담는다. 동일한 결과 메시지도 내 번호에 따라 서로 다른 배지가 된다. */
    public void finish(String body) {
        if (finished) return;
        boolean draw = body.matches("DRAW:[0-9]+(,[0-9]+)*");
        if (!draw && !body.matches("WIN:[0-9]+")) return;
        String winner = draw ? "" : body.substring(4);
        if (!draw && statuses.keySet().stream().noneMatch(id -> id.toString().equals(winner))) return;
        boolean won = winner.equals(Integer.toString(myId));
        finished = true;
        clearTrapHint();
        board.playPendingEvents();
        board.setEnabled(false);
        refreshInventory();
        result.setIcon(draw ? DRAW : won ? WIN : LOSE);
        result.getAccessibleContext().setAccessibleName(draw ? "무승부" : won ? "승리" : "패배");
        // 마지막 물방울이 터지는 장면을 결과 배지가 덮지 않게 한다.
        int delay = board.remainingDefeatMillis();
        if (delay > 0) {
            outcomeTimer.setInitialDelay(delay);
            outcomeTimer.start();
        } else {
            showOutcome();
        }
    }

    private void showOutcome() {
        outcome.setVisible(true);
        if (leave.isEnabled()) leave.requestFocusInWindow();
        board.revalidate();
        board.repaint();
    }

    /** 결과 뒤 대기실 상태가 확정되면 복귀 버튼을 연다. */
    public void waitingRoomReady() {
        if (finished && !leave.isEnabled()) {
            leave.setEnabled(true);
            if (outcome.isVisible()) leave.requestFocusInWindow();
        }
    }

    /** 결과가 확정된 뒤에는 포커스 이동으로 생긴 STOP도 전송하지 않는다. 다음 경기 시작 시 초기화된다. */
    public boolean isFinished() {
        return finished;
    }
}
