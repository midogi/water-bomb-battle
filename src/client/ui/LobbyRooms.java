package client.ui;

import common.Constants;
import client.game.CoastMap;
import client.resource.GameImages;
import java.util.EnumMap;
import java.awt.*;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;
import javax.swing.*;

/** 로비의 방 목록. 페이지와 필터는 화면에만 적용하고, 입장에는 서버의 방 번호를 사용한다. */
final class LobbyRooms extends JPanel {
    private static final int PAGE_SIZE = 8;
    private static final List<String> TITLES = List.of("산호초 한 판", "파도 타는 오후", "물방울 놀이터", "등대 앞 승부", "소라게의 초대");
    private final JPanel grid = new JPanel(new GridLayout(4, 2, 5, 5));
    private final JLabel pageLabel = new JLabel();
    private final JButton previous = new JButton("‹");
    private final JButton next = new JButton("›");
    private final JToggleButton all = new JToggleButton("전체", true);
    private final JToggleButton waiting = new JToggleButton("대기 중인 방");
    private final JButton create = new JButton("방 만들기");
    private final JButton quick = new JButton("빠른 시작");
    private final JButton join = new JButton("입장");
    private List<RoomSummary> rooms = List.of();
    private RoomSummary selected;
    private int page;
    private boolean loaded;
    private boolean pending;

    LobbyRooms(LobbyPanel.RoomListener listener, Runnable promptForTitle) {
        super(new BorderLayout(6, 6));
        setBackground(RoomStyle.SKY);
        setBorder(RoomStyle.edge(RoomStyle.LINE, 2, 7));
        JPanel header = strip(FlowLayout.LEFT);
        JLabel title = new JLabel("방 목록");
        title.setForeground(RoomStyle.NAVY);
        title.setFont(title.getFont().deriveFont(Font.BOLD, 17f));
        header.add(title);
        ButtonGroup filters = new ButtonGroup();
        for (JToggleButton filter : List.of(all, waiting)) {
            filters.add(filter);
            header.add(filter);
            filter.addActionListener(e -> { page = 0; refresh(); });
        }
        JPanel top = new JPanel(new BorderLayout());
        top.setOpaque(false);
        top.add(header, BorderLayout.CENTER);
        JToggleButton mute = new JToggleButton(soundIcon("sound-on.png"));
        mute.setSelectedIcon(soundIcon("sound-off.png"));
        mute.setMargin(new Insets(2, 5, 2, 5));
        mute.getAccessibleContext().setAccessibleName("음소거");
        mute.setToolTipText("소리 끄기");
        mute.addActionListener(e -> {
            listener.soundMuted(mute.isSelected());
            mute.setToolTipText(mute.isSelected() ? "소리 켜기" : "소리 끄기");
        });
        JPanel settings = strip(FlowLayout.RIGHT);
        JButton keys = new JButton("키 설정");
        keys.addActionListener(e -> client.game.ItemKeys.showSettings(this));
        settings.add(keys);
        settings.add(mute);
        top.add(settings, BorderLayout.EAST);
        add(top, BorderLayout.NORTH);
        grid.setOpaque(false);
        add(grid, BorderLayout.CENTER);
        JPanel footer = new JPanel(new BorderLayout());
        footer.setOpaque(false);
        JPanel pages = strip(FlowLayout.LEFT);
        previous.getAccessibleContext().setAccessibleName("이전 페이지");
        next.getAccessibleContext().setAccessibleName("다음 페이지");
        pages.add(previous);
        pages.add(pageLabel);
        pages.add(next);
        previous.addActionListener(e -> { page--; refresh(); });
        next.addActionListener(e -> { page++; refresh(); });
        footer.add(pages, BorderLayout.WEST);
        JPanel actions = strip(FlowLayout.RIGHT);
        RoomStyle.button(create, new Color(48, 183, 226), RoomStyle.NAVY);
        RoomStyle.button(quick, RoomStyle.GOLD, RoomStyle.NAVY);
        RoomStyle.button(join, RoomStyle.BLUE, Color.WHITE);
        actions.add(create);
        actions.add(quick);
        actions.add(join);
        footer.add(actions, BorderLayout.EAST);
        add(footer, BorderLayout.SOUTH);
        create.addActionListener(e -> promptForTitle.run());
        quick.addActionListener(e -> quickStart(listener));
        join.addActionListener(e -> {
            if (!pending && selected != null && selected.isJoinable()) listener.joinRequested(selected);
        });
        showLoading();
    }

    private static JPanel strip(int align) {
        JPanel row = new JPanel(new FlowLayout(align, 4, 1));
        row.setOpaque(false);
        return row;
    }

    private static Icon soundIcon(String file) {
        return new ImageIcon(GameImages.load(file).getScaledInstance(24, 24, Image.SCALE_SMOOTH));
    }

    /** 서버 목록을 아직 받지 않았을 때 빈 로비로 오인해 자동 생성하지 않도록 한다. */
    void showLoading() {
        loaded = false;
        selected = null;
        page = 0;
        rooms = List.of();
        all.setSelected(true);
        refresh();
    }

    void setRooms(List<RoomSummary> latest) {
        rooms = List.copyOf(latest);
        loaded = true;
        refresh();
    }

    void setRequestPending(boolean value) {
        pending = value;
        create.setEnabled(!pending);
        quick.setEnabled(loaded && !pending);
        join.setEnabled(!pending && selected != null && selected.isJoinable());
    }

    /** 서버에 빠른 입장을 요청한다. 함께 보내는 제목은 입장 가능한 방이 없어 서버가 새 방을 만들 때 사용한다. */
    private void quickStart(LobbyPanel.RoomListener listener) {
        if(pending || !loaded) return;
        listener.quickJoinRequested(TITLES.get(ThreadLocalRandom.current().nextInt(TITLES.size())));
    }

    /** 현재 필터와 페이지에 맞게 카드를 다시 만들고, 선택했던 방이 그대로 보이면 방 번호로 선택을 복원한다. */
    private void refresh() {
        List<RoomSummary> visible = waiting.isSelected()
                ? rooms.stream().filter(room -> room.status().equals("WAIT")).toList() : rooms;
        int pages = Math.max(1, (visible.size() + PAGE_SIZE - 1) / PAGE_SIZE);
        page = Math.min(Math.max(0, page), pages - 1);
        previous.setEnabled(page > 0);
        next.setEnabled(page + 1 < pages);
        pageLabel.setText((page + 1) + " / " + pages);
        int selectedId = selected == null ? -1 : selected.id();
        selected = null;
        grid.removeAll();
        if (visible.isEmpty()) {
            grid.setLayout(new BorderLayout());
            String empty = rooms.isEmpty() ? "현재 개설된 방이 없습니다." : "대기 중인 방이 없습니다.";
            grid.add(new JLabel(loaded ? empty : "방 목록을 불러오는 중입니다.", SwingConstants.CENTER));
        } else {
            grid.setLayout(new GridLayout(4, 2, 5, 5));
            for (int i = 0; i < PAGE_SIZE; i++) {
                int index = page * PAGE_SIZE + i;
                if (index >= visible.size()) grid.add(Box.createGlue());
                else {
                    RoomSummary room = visible.get(index);
                    if (room.id() == selectedId) selected = room;
                    grid.add(card(room));
                }
            }
        }
        setRequestPending(pending);
        grid.revalidate();
        grid.repaint();
    }

    // 목록이 갱신되거나 페이지를 넘겨도 같은 맵의 타일을 다시 그리지 않는다.
    private final EnumMap<CoastMap, Icon> thumbnails = new EnumMap<>(CoastMap.class);
    private final Icon randomMap = RoomMapPreview.icon(null, 4);

    private JButton card(RoomSummary room) {
        boolean active = room.equals(selected);
        JButton card = new JButton();
        card.setLayout(new BorderLayout(5, 1));
        card.setContentAreaFilled(false);
        card.setOpaque(true);
        card.setBackground(active ? new Color(255, 244, 204) : Color.WHITE);
        card.setBorder(RoomStyle.edge(active ? RoomStyle.GOLD : RoomStyle.LINE, 2, 4));

        CoastMap map = room.map() == null ? null : CoastMap.valueOf(room.map().name());
        String mapTitle = map == null ? "랜덤 맵" : map.title;
        Icon thumbnail = map == null ? randomMap
                : thumbnails.computeIfAbsent(map, key -> RoomMapPreview.icon(key, 4));
        JLabel preview = new JLabel(thumbnail);
        preview.getAccessibleContext().setAccessibleName(mapTitle);
        card.add(preview, BorderLayout.WEST);
        JLabel name = new JLabel();
        name.putClientProperty("html.disable", true);
        name.setText(room.title());
        name.setFont(name.getFont().deriveFont(Font.BOLD));
                JPanel description = new JPanel(new GridLayout(2, 1));
        description.setOpaque(false);
        description.add(name);
        description.add(new JLabel(mapTitle));
        card.add(description, BorderLayout.CENTER);
        String state = room.isJoinable() ? "대기 중" : room.displayStatus();
        JPanel details = new JPanel(new GridLayout(2, 1));
        details.setOpaque(false);
        JLabel badge = new JLabel(state, SwingConstants.CENTER);
        badge.setForeground(Color.WHITE);
        badge.setOpaque(true);
        badge.setBackground(room.isJoinable() ? new Color(35, 119, 77)
                : room.status().equals("PLAYING") ? new Color(165, 72, 66) : Color.DARK_GRAY);
        badge.setBorder(BorderFactory.createEmptyBorder(0, 4, 0, 4));
        details.add(badge);
        details.add(new JLabel(room.count() + " / " + Constants.MAX_PLAYERS, SwingConstants.RIGHT));
        card.add(details, BorderLayout.EAST);
        card.getAccessibleContext().setAccessibleName(room.toString() + " · " + mapTitle);
        card.setToolTipText(room.toString() + " · " + mapTitle);
        card.addActionListener(e -> { selected = room; refresh(); });
        return card;
    }
}
