package client.game;

import client.resource.GameImages;
import common.model.ItemType;
import common.model.PlayerState;
import common.protocol.ItemState;
import java.awt.*;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import javax.swing.*;

/** 실제 접속과 두 창 프리뷰가 공유하는 경기 화면. 맵 그리기는 GamePanel에 맡긴다. */
public final class MatchScreen extends JPanel {
    private static final ImageIcon WIN = new ImageIcon(GameImages.load("result-win.png"));
    private static final ImageIcon LOSE = new ImageIcon(GameImages.load("result-lose.png"));
    private static final ImageIcon DRAW = new ImageIcon(GameImages.load("result-draw.png"));
    private final JPanel outcome = new JPanel();
    private final GamePanel board;
    private final JLabel result = new JLabel("", SwingConstants.CENTER);
    private final JPanel members = new JPanel();
    private final Map<Integer, JLabel> statuses = new LinkedHashMap<>();
    private final java.util.Set<Integer> departed = new java.util.HashSet<>();
    private final Map<ItemType, JLabel> itemSlots = new EnumMap<>(ItemType.class);
    private final JButton leave = new JButton(new ImageIcon(GameImages.load("result-leave.png")));
    private final Timer outcomeTimer = new Timer(0, e -> showOutcome());
    private final Set<Integer> heldDartKeys = new HashSet<>();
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
            inventory.setBorder(BorderFactory.createEmptyBorder(0, 0, 32, 0));
            JLabel pickupHint = new JLabel("캐릭터 중심으로 줍기");
            pickupHint.setFont(pickupHint.getFont().deriveFont(11f));
            inventory.add(pickupHint);
            for (ItemArt art : ItemArt.values()) {
                JLabel slot = new JLabel("", art.slotIcon, SwingConstants.LEADING);
                slot.setOpaque(true);
                slot.setBackground(new Color(242, 249, 245));
                slot.setBorder(BorderFactory.createEmptyBorder(1, 4, 1, 2));
                slot.setToolTipText(art.type == ItemType.NEEDLE ? "물방울에 갇혔을 때 사용" : "움직일 수 있을 때 사용");
                itemSlots.put(art.type, slot);
                inventory.add(slot);
                bindItemKey(art, onItem);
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

    /** 새 경기의 시작 명단으로 카드와 입력 상태를 초기화한다. 좌표가 올 때마다 카드를 다시 만들 필요는 없다. */
    public void start(GameBoard initial, int myId, Map<Integer, GamePanel.Appearance> appearances) {
        this.myId = myId;
        finished = false;
        outcomeTimer.stop();
        outcome.setVisible(false);
        leave.setEnabled(false);
        board.setEnabled(true);
        heldDartKeys.clear();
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

    public void updateInventory(Map<ItemType, Integer> inventory, boolean invisible, boolean lensActive) {
        this.inventory = Map.copyOf(inventory);
        this.invisible = invisible;
        board.setLocalInvisible(invisible);
        this.lensActive = lensActive;
        refreshInventory();
    }

    private void refreshInventory() {
        for (var entry : itemSlots.entrySet()) {
            ItemArt art = ItemArt.forType(entry.getKey());
            int count = inventory.getOrDefault(art.type, 0);
            boolean active = (art.type == ItemType.INVISIBILITY && invisible)
                    || (art.type == ItemType.LENS && lensActive);
            JLabel slot = entry.getValue();
            slot.setText(art.key + "  " + art.name + " ×" + count + (active ? " · 사용 중" : ""));
            boolean usable = canUseItem(art.type);
            // 바늘은 갇히기 전에도 보유량이 보여야 한다. 실제 사용 키에는 상태 검사를 유지한다.
            slot.setEnabled(art.type == ItemType.NEEDLE ? count > 0 : usable);
            if (art.type != ItemType.DART) getActionMap().get(art.type).setEnabled(usable);
        }
    }

    private boolean canUseItem(ItemType type) {
        return board.isEnabled() && !finished && type.canUseIn(myState) && inventory.getOrDefault(type, 0) > 0;
    }

    /** 숫자를 뗄 때 한 번만 요청해 키를 길게 눌러도 여러 개가 연달아 소모되지 않게 한다. */
    private void bindItemKey(ItemArt art, Consumer<ItemType> onItem) {
        InputMap keys = getInputMap(WHEN_IN_FOCUSED_WINDOW);
        if (art.type == ItemType.DART) {
            bindDartPress(keys, onItem);
            return;
        }
        keys.put(KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_0 + art.key, 0, true), art.type);
        keys.put(KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_NUMPAD0 + art.key, 0, true), art.type);
        getActionMap().put(art.type, new AbstractAction() {
            @Override
            public void actionPerformed(java.awt.event.ActionEvent event) {
                if (canUseItem(art.type)) onItem.accept(art.type);
            }
        });
    }

    /** 다트는 키를 누르는 순간 발사하고, 손을 떼기 전까지 자동 반복 입력을 무시한다. */
    private void bindDartPress(InputMap keys, Consumer<ItemType> onItem) {
        for (int key : new int[]{java.awt.event.KeyEvent.VK_4, java.awt.event.KeyEvent.VK_NUMPAD4}) {
            String press = "dart-press-" + key;
            String release = "dart-release-" + key;
            keys.put(KeyStroke.getKeyStroke(key, 0, false), press);
            keys.put(KeyStroke.getKeyStroke(key, 0, true), release);
            getActionMap().put(press, new AbstractAction() {
                public void actionPerformed(java.awt.event.ActionEvent e) {
                    if (heldDartKeys.add(key) && canUseItem(ItemType.DART))
                        onItem.accept(ItemType.DART);
                }
            });
            getActionMap().put(release, new AbstractAction() {
                public void actionPerformed(java.awt.event.ActionEvent e) { heldDartKeys.remove(key); }
            });
        }
        board.addFocusListener(new java.awt.event.FocusAdapter() {
            public void focusLost(java.awt.event.FocusEvent e) { heldDartKeys.clear(); }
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

    public void updateState(GameBoard.State state, ItemState itemChanges) {
        if (finished) return;
        if (itemChanges != null) {
            board.setLensUsers(itemChanges.visibleLensUsers());
            board.updateItems(itemChanges.ground().stream()
                    .map(item -> new GamePanel.ItemMarker(item.col(), item.row(), item.type())).toList());
            updateInventory(itemChanges.inventory(), itemChanges.invisible(), itemChanges.lensActive());
        }
        PlayerState previous = myState;
        myState = null;
        for (GameBoard.Player player : state.players()) {
            if (player.id() == myId) myState = player.state();
            JLabel label = statuses.get(player.id());
            if (label != null && !departed.contains(player.id())) label.setText(stateName(player.state()));
        }
        if (myState != previous) refreshInventory();
        board.updateState(state);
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
        board.playPendingEvents();
        board.setEnabled(false);
        refreshInventory();
        result.setIcon(draw ? DRAW : won ? WIN : LOSE);
        result.getAccessibleContext().setAccessibleName(draw ? "무승부" : won ? "승리" : "패배");
        // 마지막 물방울이 터지는 장면을 결과 배지가 덮지 않게 한다.
        int delay = board.remainingBubblePopMillis();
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
