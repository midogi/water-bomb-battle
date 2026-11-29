package client.ui;

import client.resource.Avatar;
import java.awt.*;
import javax.swing.*;

/** 칸 수와 숫자를 함께 보여 주어 색상을 구분하기 어려워도 캐릭터를 비교할 수 있다. */
final class AvatarStatsPanel extends JPanel {
    private static final int CELLS = 10;
    private static final Color FILLED = new Color(94, 211, 102);
    private static final Color EMPTY = new Color(60, 95, 129);
    private final JLabel name = new JLabel("", SwingConstants.CENTER);
    private final Gauge bombs = new Gauge("물폭탄");
    private final Gauge range = new Gauge("물줄기");
    private final Gauge speed = new Gauge("속도");

    AvatarStatsPanel() {
        super(new BorderLayout(0, 2));
        setBackground(RoomStyle.NAVY);
        setBorder(BorderFactory.createEmptyBorder(3, 6, 4, 6));
        name.setForeground(Color.WHITE);
        name.setFont(name.getFont().deriveFont(Font.BOLD, 15f));
        add(name, BorderLayout.NORTH);
        JPanel rows = new JPanel(new GridLayout(3, 1, 0, 1));
        rows.setOpaque(false);
        rows.add(bombs);
        rows.add(range);
        rows.add(speed);
        add(rows);
    }

    void showAvatar(Avatar avatar) {
        name.setText(avatar == Avatar.NONE ? "캐릭터를 선택하세요" : avatar.label + " · 능력치");
        bombs.setValue(avatar.bombCount);
        range.setValue(avatar.blastRange);
        speed.setValue(avatar.speed);
        setToolTipText(avatar.statHint());
    }

    private static final class Gauge extends JPanel {
        private final JPanel cells = new JPanel(new GridLayout(1, CELLS, 2, 0));
        private final JLabel value = new JLabel("", SwingConstants.RIGHT);

        Gauge(String title) {
            super(new BorderLayout(5, 0));
            setOpaque(false);
            JLabel label = new JLabel(title);
            label.setForeground(Color.WHITE);
            label.setPreferredSize(new Dimension(44, label.getPreferredSize().height));
            add(label, BorderLayout.WEST);
            cells.setOpaque(false);
            cells.setBorder(BorderFactory.createEmptyBorder(2, 0, 2, 0));
            for (int i = 0; i < CELLS; i++) cells.add(new JPanel());
            add(cells, BorderLayout.CENTER);
            value.setForeground(Color.WHITE);
            add(value, BorderLayout.EAST);
        }

        void setValue(int amount) {
            for (int i = 0; i < CELLS; i++) {
                cells.getComponent(i).setBackground(i < amount ? FILLED : EMPTY);
            }
            value.setText(amount == 0 ? "–" : Integer.toString(amount));
        }
    }
}
