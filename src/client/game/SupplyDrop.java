package client.game;

import client.resource.GameImages;
import common.Constants;
import common.model.ItemType;
import common.model.PickupKind;
import java.awt.*;
import java.awt.image.BufferedImage;

/** 두 창에서 같은 경기 틱을 사용해 예고, 비행, 낙하, 착지를 같은 순간에 그린다. */
public record SupplyDrop(int col, int row, PickupKind kind, long startTick) {
    private enum UpgradeArt {
        CAPACITY("물폭탄 개수", "capacity"), STREAM("물줄기 길이", "stream"), SPEED("이동 속도", "speed");
        public final String label;
        final BufferedImage image;
        UpgradeArt(String label, String asset) {
            this.label = label;
            image = GameImages.load("supply-" + asset + ".png");
        }
    }

    static BufferedImage image(PickupKind kind) {
        if (kind instanceof ItemType active) return ItemArt.forType(active).image;
        return UpgradeArt.valueOf(((PickupKind.Upgrade) kind).name()).image;
    }

    static String label(PickupKind kind) {
        if (kind instanceof ItemType active) return ItemArt.forType(active).name;
        return UpgradeArt.valueOf(((PickupKind.Upgrade) kind).name()).label;
    }

    /** 서버가 보낸 착지 칸, 아이템 종류, 출발 틱을 읽어 한 번의 비행을 구성한다. 좌표는 타일 단위다. */
    public static SupplyDrop parse(String body) {
        String[] f = body.split(":", -1);
        if (f.length != 5 || !f[0].equals("SUPPLY_DROP")) throw new IllegalArgumentException("Invalid supply event");
        int col = Integer.parseInt(f[1]), row = Integer.parseInt(f[2]);
        long tick = Long.parseLong(f[4]);
        if (col < 0 || col >= Constants.MAP_COLUMNS || row < 0 || row >= Constants.MAP_ROWS || tick < 0)
            throw new IllegalArgumentException("Invalid supply location or tick");
        return new SupplyDrop(col, row, PickupKind.parse(f[3]), tick);
    }

    private static final BufferedImage PLANE = GameImages.load("supply-plane.png");
    private static final int RELEASE = 25, LAND = 50;
    public boolean landed(long tick) { return tick - startTick >= LAND; }

    /** 출발 후 지난 틱 수로 비행기와 낙하 위치를 그린다. 실제 경기에서 착지 후 바닥에 남을 아이템은 서버의 ITEM_STATE가 정한다. */
    void draw(Graphics2D g, long tick) {
        int tile = Constants.TILE_SIZE;
        int x = col * tile, y = row * tile;
        long age = Math.max(0, tick - startTick);
        if (landed(tick)) {
            g.drawImage(image(kind), x + 4, y + 4, tile - 8, tile - 8, null);
            return;
        }
        int cx = x + tile / 2;
        int altitude = Math.min(76, y);
        g.setColor(new Color(255, 225, 94, 190));
        g.drawOval(x + 3, y + 6, tile - 6, tile - 12);
        int planeX = age <= RELEASE ? -45 + (int)((cx + 45) * age / RELEASE)
                : cx + (int)((Constants.MAP_COLUMNS * tile + 45 - cx) * (age - RELEASE) / (LAND - RELEASE));
        g.drawImage(PLANE, planeX - 24, y - altitude, 48, 48, null);
        if (age >= RELEASE) {
            int dropY = y - (int)(altitude * (LAND - age) / (LAND - RELEASE));
            g.setColor(new Color(255, 236, 168));
            g.fillArc(cx - 12, dropY, 24, 18, 0, 180);
            g.setColor(new Color(35, 72, 80));
            g.drawLine(cx - 12, dropY + 9, cx, dropY + 17);
            g.drawLine(cx + 12, dropY + 9, cx, dropY + 17);
            g.drawImage(image(kind), cx - 12, dropY + 12, 24, 24, null);
        }
    }
}
