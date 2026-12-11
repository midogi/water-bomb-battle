package client.ui;

import client.resource.Avatar;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.*;
import java.util.EnumMap;
import java.util.function.BiConsumer;
import java.util.function.IntConsumer;
import javax.swing.*;

final class WaitingRoomPanel extends JPanel {
    interface ReadyListener {
        /** 준비 버튼을 누르면 방 번호와 원하는 준비 상태를 알려 준다. 실제 창은 서버 요청에, 미리보기는 로컬 상태 변경에 연결한다. */
        void readyRequested(int roomId, boolean ready);
    }

    private final CardLayout actionLayout = new CardLayout();
    private final JPanel actionPanel = new JPanel(actionLayout);
    private final JLabel heading = new JLabel("", SwingConstants.CENTER);
    private final JPanel cards = new JPanel(new GridLayout(2, 2, 8, 8));
    private final EnumMap<Avatar, JButton> choices = new EnumMap<>(Avatar.class);
    private final RoomMapPreview mapPreview = new RoomMapPreview();
    private final JButton readyButton = new JButton("준비");
    private final JButton startButton = new JButton("게임 시작");
    private final JButton leaveButton = new JButton("방 나가기");
    private ChatPane roomChat;
    private boolean leaving;
    private RoomInfo room;
    private RoomInfo.Member me;
    // 내가 요청한 선택을 기억해 두었다가 새 방 정보에 반영되면 버튼 잠금을 푼다.
    private Avatar awaitingAvatar;
    // null이면 대기 중인 요청이 없다. false는 준비 취소 응답을 기다리는 중이라는 뜻이다.
    private Boolean awaitingReady;
    private boolean awaitingStart;
    private BiConsumer<Integer, Integer> onKick;
    private final java.util.List<JMenuItem> kickItems = new java.util.ArrayList<>();
    private Integer awaitingKick;

    /** 실제 서버 세션이 있는 대기실에서만 강제퇴장을 제공한다. */
    void setKickHandler(BiConsumer<Integer, Integer> handler) {
        onKick = handler;
    }

    private static final Color INK = RoomStyle.NAVY;
    private static final Color CREAM = Color.WHITE;
    private static final Color GOLD = RoomStyle.GOLD;
    private final AvatarStatsPanel stats = new AvatarStatsPanel();
    private Avatar hovered;
    /** 캐릭터를 고르지 않은 참가자와 선택 버튼에 사용할 물음표 그림을 지정한 크기로 만든다. */
    static Icon unknownIcon(int size) {
        java.awt.image.BufferedImage image = new java.awt.image.BufferedImage(size, size,
                java.awt.image.BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = image.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setColor(INK);
            g.fillOval(1, 1, size - 2, size - 2);
            g.setColor(new Color(123, 212, 204));
            g.fillOval(3, 3, size - 6, size - 6);
            g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, size * 2 / 3));
            FontMetrics metrics = g.getFontMetrics();
            g.setColor(INK);
            g.drawString("?", (size - metrics.stringWidth("?")) / 2,
                    (size - metrics.getHeight()) / 2 + metrics.getAscent());
        } finally {
            g.dispose();
        }
        return new ImageIcon(image);
    }
    private static final Icon UNKNOWN = unknownIcon(48);

    /** 참가자, 선택, 채팅, 맵 영역을 배치한다. 소켓 처리는 생성할 때 받은 함수에 맡겨 미리보기에서도 같은 화면을 쓴다. */
    WaitingRoomPanel(ReadyListener ready, IntConsumer start, BiConsumer<Integer, Avatar> select,
            BiConsumer<Integer, String> chat, BiConsumer<Integer, RoomEmoji> emoji, IntConsumer leave) {
        setBackground(RoomStyle.NAVY);
        setLayout(new BorderLayout(0, 8));
        setBorder(BorderFactory.createEmptyBorder(14, 14, 14, 14));
        heading.setFont(heading.getFont().deriveFont(Font.BOLD, 24f));
        JPanel header = new JPanel(new BorderLayout(8, 0));
        header.setOpaque(false);
        header.add(heading, BorderLayout.CENTER);
        heading.setForeground(Color.WHITE);
        RoomStyle.button(leaveButton, RoomStyle.BLUE, Color.WHITE);
        header.add(leaveButton, BorderLayout.EAST);
        add(header, BorderLayout.NORTH);
        leaveButton.addActionListener(e -> {
            // 응답을 기다리는 동안에는 같은 방에 퇴장이나 채팅을 한 번 더 보내지 않는다.
            leaving = true;
            updateButtons();
            leave.accept(room.roomId());
        });

        cards.setOpaque(false);
        JPanel grid = new JPanel(new GridBagLayout());
        grid.setOpaque(false);
        put(grid, section("참가자", cards), 0, 0);
        put(grid, createCharacterSection(select), 1, 0);
        put(grid, createChatSection(chat, emoji), 0, 1);
        put(grid, createMapSection(ready, start), 1, 1);
        add(grid, BorderLayout.CENTER);

        updateButtons();
    }

    /** 캐릭터별 버튼을 만들고 클릭하면 방 번호와 선택값을 전달한다. 카드 그림은 새 방 정보가 올 때 바꾼다. */
    private JPanel createCharacterSection(BiConsumer<Integer, Avatar> select) {
        JPanel picker = new JPanel(new GridLayout(2, 3, 4, 4));
        picker.setOpaque(false);
        for (Avatar avatar : Avatar.values()) {
            JButton button = new JButton(avatar.label);
            if (avatar.image != null) {
                button.setIcon(new ImageIcon(avatar.image.getScaledInstance(34, 34, Image.SCALE_SMOOTH)));
            } else {
                button.setIcon(unknownIcon(34));
            }
            button.setVerticalTextPosition(SwingConstants.BOTTOM);
            button.setHorizontalTextPosition(SwingConstants.CENTER);
            RoomStyle.button(button, CREAM, INK);
            button.setMargin(new Insets(1, 1, 1, 1));
            button.addMouseListener(new MouseAdapter() {
                @Override public void mouseEntered(MouseEvent e) { hovered = avatar; refreshStats(); }
                @Override public void mouseExited(MouseEvent e) { hovered = null; refreshStats(); }
            });
            choices.put(avatar, button);
            picker.add(button);
            button.addActionListener(e -> {
                // 카드 그림은 showRoom()에서 바꾼다. 여기서 바로 바꾸면 거절된 선택도 성공처럼 보인다.
                awaitingAvatar = avatar;
                updateButtons();
                select.accept(room.roomId(), avatar);
            });
        }
        JPanel group = section("캐릭터 선택", picker);
        group.add(stats, BorderLayout.SOUTH);
        refreshStats();
        return group;
    }

    /** 마우스를 치우면 서버가 승인한 내 캐릭터의 능력치로 돌아간다. */
    private void refreshStats() {
        Avatar avatar = hovered != null ? hovered : me == null ? Avatar.NONE : me.avatar();
        stats.showAvatar(avatar);
    }

    /** 채팅 기록과 입력칸을 만든다. Enter와 전송 버튼이 같은 검사를 거쳐 입력한 메시지를 보낸다. */
    private JPanel createChatSection(BiConsumer<Integer, String> chat, BiConsumer<Integer, RoomEmoji> sendEmoji) {
        roomChat = new ChatPane("방 채팅", text -> {
            if (room != null && !leaving) chat.accept(room.roomId(), text);
        }, selected -> {
            if (room != null && !leaving) sendEmoji.accept(room.roomId(), selected);
        });
        return section("방 채팅", roomChat);
    }

    /** 두 창 미리보기에서 같은 선택을 표시하고 방장에게만 변경 동작을 연결한다. */
    void showMap(client.game.CoastMap map, java.util.function.Consumer<client.game.CoastMap> onPick) {
        mapPreview.setMap(map, onPick);
    }

    /** 대기실에 축소 맵과 역할별 동작 버튼을 만든다. 준비·시작을 누르면 등록한 함수에 요청을 전달한다. */
    private JPanel createMapSection(ReadyListener ready, IntConsumer start) {
        JPanel map = section("맵 선택", mapPreview);
        actionPanel.add(readyButton, "ready");
        actionPanel.add(startButton, "start");
        RoomStyle.button(startButton, GOLD, INK);
        RoomStyle.button(readyButton, GOLD, INK);
        map.add(actionPanel, BorderLayout.SOUTH);
        readyButton.addActionListener(e -> {
            awaitingReady = !me.ready();
            updateButtons();
            ready.readyRequested(room.roomId(), awaitingReady);
        });
        startButton.addActionListener(e -> {
            awaitingStart = true;
            updateButtons();
            start.accept(room.roomId());
        });
        return map;
    }

    /** 네 화면 영역에서 공통으로 쓸 제목, 테두리, 내용 배치를 갖춘 패널을 만든다. */
    private static JPanel section(String title, JComponent content) {
        JPanel panel = RoomStyle.section(title);
        panel.add(content, BorderLayout.CENTER);
        panel.setMinimumSize(new Dimension(0, 0));
        panel.setPreferredSize(new Dimension(0, 0));
        return panel;
    }

    /** 생성자가 각 영역을 지정한 행과 열에 배치할 때 쓴다. 왼쪽 참가자·채팅 영역을 오른쪽보다 넓게 둔다. */
    private static void put(JPanel grid, JPanel section, int col, int row) {
        GridBagConstraints c = new GridBagConstraints();
        c.gridx = col;
        c.gridy = row;
        c.weightx = col == 0 ? 0.62 : 0.38;
        c.weighty = row == 0 ? 0.60 : 0.40;
        c.fill = GridBagConstraints.BOTH;
        c.insets = new Insets(3, 3, 3, 3);
        grid.add(section, c);
    }

    /** 새 방에 들어가거나 연결이 끝나면 이전 방의 대화와 입력 중이던 문장을 지운다. */
    private void clearChat() {
        roomChat.clear();
    }

    /** MainFrame이 ROOM_LIST를 받았을 때 단순 목록 갱신과 내가 요청한 퇴장을 구분하는 데 쓴다. */
    boolean isLeavePending() {
        return leaving;
    }

    /** 퇴장 확인 또는 연결 종료 때 호출한다. 같은 방에 다시 들어가도 이전 채팅과 요청 상태가 남지 않게 한다. */
    void resetRoom() {
        room = null;
        me = null;
        hovered = null;
        refreshStats();
        leaving = false;
        clearChat();
        requestFinished();
    }

    void appendChat(String message) {
        roomChat.appendChat(message);
    }

    void appendEmoji(String nickname, RoomEmoji emoji) {
        roomChat.appendEmoji(nickname, emoji);
    }

    /** 실제 창은 ROOM_INFO를 받을 때, 미리보기는 참가자 상태가 바뀔 때 호출한다. 같은 방 정보라도 내 번호에 따라 버튼이 달라진다. */
    void showRoom(RoomInfo info, int myId) {
        if (room == null || room.roomId() != info.roomId()) {
            clearChat();
            requestFinished();
        }
        room = info;
        me = info.member(myId);
        // 다른 사람의 준비 변경으로도 명단이 온다. 대상이 빠진 명단을 받아야 강퇴가 끝난다.
        if (awaitingKick != null && info.member(awaitingKick) == null) awaitingKick = null;
        refreshStats();
        // ROOM_INFO는 다른 참가자가 준비해도 도착한다. 내 카드에 요청한 값이 들어왔을 때만 잠금을 푼다.
        if (me != null && awaitingAvatar == me.avatar()) awaitingAvatar = null;
        if (me != null && awaitingReady != null && awaitingReady == me.ready()) awaitingReady = null;
        String roomNumber = info.roomId() + "번 방";
        heading.setText(info.title().isBlank() ? roomNumber + " 대기실" : roomNumber + " · " + info.title());
        heading.setToolTipText(heading.getText());
        cards.removeAll();
        kickItems.clear();
        for (RoomInfo.Member member : info.members()) {
            cards.add(card(member, myId));
        }
        while (cards.getComponentCount() < 4) cards.add(card(null, myId));
        cards.revalidate();
        cards.repaint();
        updateButtons();
    }

    /** showRoom()이 참가자 한 명의 그림·이름·준비 상태를 카드로 만들 때 쓴다. 참가자가 없으면 빈 자리로 표시한다. */
    private JPanel card(RoomInfo.Member member, int myId) {
        JPanel card = new JPanel(new BorderLayout()) {
            /** Swing이 참가자 카드를 그릴 때 호출한다. 캐릭터와 글씨 뒤에 보일 둥근 카드 바탕을 칠한다. */
            @Override
            protected void paintComponent(Graphics g) {
                g.setColor(member == null ? RoomStyle.SKY : Color.WHITE);
                g.fillRoundRect(0, 0, getWidth(), getHeight(), 14, 14);
                super.paintComponent(g);
            }
        };
        card.setOpaque(false);
        card.setBorder(RoomStyle.edge(RoomStyle.LINE, 1, 3));
        card.setPreferredSize(new Dimension(162, 128));
        JLabel portrait = new JLabel("", SwingConstants.CENTER);
        card.add(portrait, BorderLayout.CENTER);
        if (member == null) {
            portrait.setText("빈 자리");
            return card;
        }
        Avatar avatar = member.avatar();
        if (avatar.image == null) {
            portrait.setIcon(UNKNOWN);
            portrait.setToolTipText(avatar.label);
        }
        else portrait.setIcon(new ImageIcon(avatar.image.getScaledInstance(54, 54, Image.SCALE_SMOOTH)));
        JPanel caption = new JPanel(new GridLayout(2, 1));
        caption.setOpaque(false);
        String roles = (member.id() == room.hostId() ? " [방장]" : "") + (member.id() == myId ? " (나)" : "");
        JLabel name = new JLabel("", SwingConstants.CENTER);
        name.putClientProperty("html.disable", true);
        name.setText(member.nickname() + roles);
        name.setToolTipText(name.getText());
        caption.add(name);
        boolean host = member.id() == room.hostId();
        JLabel status = new JLabel(host ? "방장" : member.ready() ? "준비 완료" : "준비 전", SwingConstants.CENTER);
        status.setOpaque(true);
        status.setFont(status.getFont().deriveFont(Font.BOLD));
        if (host) {
            // 방장: 파란 바탕에 흰 글씨
            status.setBackground(new Color(35, 105, 170));
            status.setForeground(Color.WHITE);
        } else if (member.ready()) {
            // 준비한 참가자: 노란 바탕에 진한 글씨
            status.setBackground(GOLD);
            status.setForeground(INK);
        } else {
            // 준비 전 참가자: 흐린 바탕과 글씨
            status.setBackground(new Color(214, 228, 223));
            status.setForeground(new Color(102, 121, 117));
        }
        status.setToolTipText(host ? "방장" : member.ready() ? "준비 완료" : "준비 전");
        caption.add(status);
        card.add(caption, BorderLayout.SOUTH);
        if (onKick != null && myId == room.hostId() && member.id() != myId) {
            int roomId = room.roomId();
            JPopupMenu menu = new JPopupMenu();
            JMenuItem kick = menu.add("강제퇴장");
            kick.addActionListener(e -> confirmKick(roomId, member));
            kickItems.add(kick);
            card.setComponentPopupMenu(menu);
            // 그림, 닉네임, 준비 상태 어디를 우클릭해도 같은 참가자의 메뉴를 연다.
            for (JComponent part : new JComponent[] {portrait, caption, name, status}) {
                part.setInheritsPopupMenu(true);
            }
        }
        return card;
    }

    /** 방장이 확인을 누른 시점에 대상이 같은 방에 있는지 다시 살핀 뒤 서버에 강퇴를 요청한다. 참가자 카드는 갱신된 방 명단에서 빠진다. */
    private void confirmKick(int roomId, RoomInfo.Member target) {
        int choice = JOptionPane.showOptionDialog(this, target.nickname() + "님을 방에서 내보낼까요?",
                "강제퇴장", JOptionPane.YES_NO_OPTION, JOptionPane.QUESTION_MESSAGE, null,
                new String[] {"내보내기", "취소"}, "취소");
        // 확인창이 열린 사이 방이나 참가자 명단이 바뀔 수 있다.
        if (choice != 0 || !isShowing() || leaving || awaitingStart || awaitingKick != null
                || room == null || room.roomId() != roomId || me == null || me.id() != room.hostId()
                || room.member(target.id()) == null) return;
        awaitingKick = target.id();
        updateButtons();
        onKick.accept(roomId, target.id());
    }

    /** 요청 거절이나 방 전환 등으로 이전 요청을 더 기다릴 필요가 없어지면 잠금을 풀고 버튼 상태를 다시 계산한다. */
    void requestFinished() {
        awaitingAvatar = null;
        awaitingReady = null;
        awaitingStart = false;
        awaitingKick = null;
        updateButtons();
    }

    /** 선택·준비 상태가 바뀔 때 호출한다. 남이 사용 중인 캐릭터를 막고 방장에게는 시작, 일반 참가자에게는 준비 버튼을 보여 준다. */
    private void updateButtons() {
        boolean inRoom = me != null && !leaving;
        roomChat.setInputEnabled(inRoom);
        boolean idle = inRoom && awaitingAvatar == null && awaitingReady == null && !awaitingStart && awaitingKick == null;
        for (JMenuItem kick : kickItems) kick.setEnabled(idle);
        leaveButton.setEnabled(inRoom && awaitingKick == null);
        for (Avatar avatar : choices.keySet()) {
            JButton button = choices.get(avatar);
            RoomInfo.Member owner = room == null ? null : room.owner(avatar);
            boolean taken = owner != null && me != null && owner.id() != me.id();
            if (avatar != Avatar.NONE) button.setText(taken ? "사용 중" : null);
            button.setBorder(BorderFactory.createLineBorder(me != null && avatar == me.avatar() ? INK : RoomStyle.LINE, 2));
            //button.setToolTipText(taken ? owner.nickname() + " 사용 중" : null);
            button.setEnabled(idle && (me.id() == room.hostId() || !me.ready()) && avatar != me.avatar() && !taken);
        }
        readyButton.setText(me != null && me.ready() ? "준비 취소" : "준비");
        readyButton.setEnabled(idle && (me.ready() || me.avatar() != Avatar.NONE));
        boolean host = me != null && room.hostId() == me.id();
        actionLayout.show(actionPanel, host ? "start" : "ready");
        startButton.setEnabled(idle && host && room.canStart());
    }
}
