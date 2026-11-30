package client.ui;

import java.awt.*;
import javax.swing.*;
import javax.swing.border.Border;

/** 로비와 대기실이 같은 바탕색, 구역 제목, 버튼 모양을 사용하도록 한다. */
final class RoomStyle {
    static final Color NAVY = new Color(20, 56, 98);
    static final Color BLUE = new Color(17, 83, 143);
    static final Color LINE = new Color(179, 209, 234);
    static final Color SKY = new Color(233, 246, 253);
    static final Color GOLD = new Color(255, 204, 68);

    private RoomStyle() {}

    static Border edge(Color color, int thickness, int padding) {
        return BorderFactory.createCompoundBorder(BorderFactory.createLineBorder(color, thickness, true),
                BorderFactory.createEmptyBorder(padding, padding, padding, padding));
    }

    static JPanel section(String title) {
        JPanel panel = new JPanel(new BorderLayout(6, 5));
        panel.setBackground(SKY);
        panel.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createTitledBorder(
                BorderFactory.createLineBorder(LINE, 2, true), title, 0, 0,
                UIManager.getFont("Label.font").deriveFont(Font.BOLD), BLUE),
                BorderFactory.createEmptyBorder(2, 6, 5, 6)));
        return panel;
    }

    /** 방 목록에는 지형 정보가 오지 않는다. 접힌 지도와 물음표로 미확인 상태를 표시한다. */
    static Icon mapPlaceholder() {
        java.awt.image.BufferedImage image = new java.awt.image.BufferedImage(46, 36,
                java.awt.image.BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = image.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setColor(SKY);
            g.fillRoundRect(0, 0, 46, 36, 9, 9);
            for (int fold = 0; fold < 3; fold++) {
                int x = 6 + fold * 11;
                int top = fold == 1 ? 5 : 9;
                int end = fold == 1 ? 9 : 5;
                g.setColor(fold == 1 ? BLUE : new Color(65, 157, 198));
                g.fillPolygon(new int[] {x, x + 11, x + 11, x},
                        new int[] {top, end, end + 22, top + 22}, 4);
            }
            g.setColor(Color.WHITE);
            g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 15));
            g.drawString("?", 19, 23);
        } finally {
            g.dispose();
        }
        return new ImageIcon(image);
    }

    static void button(JButton button, Color background, Color foreground) {
        button.setContentAreaFilled(false);
        button.setOpaque(true);
        button.setBackground(background);
        button.setForeground(foreground);
        button.setFont(button.getFont().deriveFont(Font.BOLD));
        button.setBorder(edge(LINE, 1, 6));
    }
}
