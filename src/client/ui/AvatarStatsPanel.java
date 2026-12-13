package client.ui;

import client.resource.Avatar;
import common.model.CharacterType;
import java.awt.*;
import javax.swing.*;

/** 선택한 캐릭터의 경기 능력치를 게이지와 숫자로 보여 준다. */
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

    /** 마우스로 가리킨 캐릭터의 능력치만 미리 보여 준다. 속도는 칸 수만 반올림하고 숫자는 원래 값을 쓴다. */
    void showAvatar(Avatar avatar) {
        CharacterType type = avatar.characterType();
        boolean selected = type != CharacterType.NONE;
        name.setText(selected ? avatar.label + " · 능력치" : "캐릭터를 선택하세요");
        bombs.setValue(selected ? type.bombLimit() : 0);
        range.setValue(selected ? type.blastRange() : 0);
        speed.setValue(selected ? (int) Math.round(type.movePixelsPerTick()) : 0,
                selected ? avatar.moveSpeedText() : "–");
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
            setValue(amount, amount == 0 ? "–" : Integer.toString(amount));
        }

        void setValue(int amount, String number) {
            for (int i = 0; i < CELLS; i++) {
                cells.getComponent(i).setBackground(i < amount ? FILLED : EMPTY);
            }
            value.setText(number);
        }
    }
}
